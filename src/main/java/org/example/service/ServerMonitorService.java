package org.example.service;

import com.aliyun.cms20190101.Client;
import com.aliyun.cms20190101.models.DescribeMetricLastRequest;
import com.aliyun.cms20190101.models.DescribeMetricLastResponse;
import com.aliyun.teaopenapi.models.Config;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.config.ServerMonitorProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 从阿里云云监控（CloudMonitor）拉取单台 ECS 主机的 CPU/内存/负载/磁盘/网络等指标。
 * 替代原 Prometheus + node_exporter 方案，无需在服务器上部署任何采集组件。
 */
@Service
public class ServerMonitorService {

    private static final Logger logger = LoggerFactory.getLogger(ServerMonitorService.class);

    private static final String CMS_NAMESPACE = "acs_ecs_dashboard";

    private static final DateTimeFormatter QUERIED_AT_DISPLAY =
            DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss");

    private final ServerMonitorProperties properties;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private volatile Client cmsClient;

    public ServerMonitorService(ServerMonitorProperties properties) {
        this.properties = properties;
    }

    /** 懒加载云监控客户端（凭据变更时需重建） */
    private synchronized Client getClient() throws Exception {
        if (cmsClient == null) {
            Config config = new Config()
                    .setAccessKeyId(properties.getAliyunAccessKeyId())
                    .setAccessKeySecret(properties.getAliyunAccessKeySecret())
                    .setEndpoint("metrics." + properties.getAliyunRegion() + ".aliyuncs.com");
            cmsClient = new Client(config);
        }
        return cmsClient;
    }

    public Map<String, Object> snapshot() {
        if (!properties.isEnabled()) {
            return Map.of("ok", false, "error", "server-monitor.enabled=false");
        }
        if (properties.isMockEnabled() || !properties.isCloudMonitorConfigured()) {
            return buildMockSnapshot();
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("host", properties.getTargetHost());
        out.put("instanceId", properties.getAliyunInstanceId());
        out.put("dataSource", "aliyun-cloudmonitor");
        putQueriedAtFields(out, Instant.now());

        out.put("refreshSeconds", properties.getRefreshSeconds());
        putMetric(out, "cpuPercent", fetchLatest("CPUUtilization", null));
        putMetric(out, "memoryPercent", fetchLatest("memory_usedutilization", null));
        putMetric(out, "load1", fetchLatest("load_1m", null));
        putMetric(out, "diskRootPercent", fetchLatest("diskusage_utilization", "C:\\"));
        // 云监控网络速率单位为 bit/s，转换为字节/秒与原字段语义保持一致
        putMetric(out, "networkReceiveBps", fetchLatest("InternetInRate", null, v -> v / 8.0));
        putMetric(out, "networkTransmitBps", fetchLatest("InternetOutRate", null, v -> v / 8.0));

        out.put("unitHints", Map.of(
                "cpuPercent", "% CPU 使用率",
                "memoryPercent", "% 内存使用率",
                "load1", "1 分钟平均负载",
                "diskRootPercent", "% 根分区已用",
                "networkReceiveBps", "字节/秒 入站（前端显示为 Mb/s）",
                "networkTransmitBps", "字节/秒 出站（前端显示为 Mb/s）"
        ));
        return out;
    }

    private interface ValueTransform {
        double apply(double v);
    }

    private void putMetric(Map<String, Object> out, String key, MetricResult result) {
        if (result == null) {
            out.put(key, null);
            out.put(key + "Error", "无数据（检查云监控是否已开通及实例 ID 是否正确）");
            return;
        }
        if (result.error != null) {
            logger.warn("云监控查询失败 [{}]: {}", key, result.error);
            out.put(key, null);
            out.put(key + "Error", result.error);
            return;
        }
        double raw = result.value;
        out.put(key, "load1".equals(key) ? round3(raw) : round2(raw));
        out.put(key + "Error", null);
    }

    private static class MetricResult {
        Double value;
        String error;

        MetricResult(Double value, String error) {
            this.value = value;
            this.error = error;
        }
    }

    /**
     * 调用云监控 DescribeMetricLast 获取指定指标的最新值。
     *
     * @param metricName 云监控指标名，如 CPUUtilization
     * @param mountPoint 磁盘指标时过滤挂载点（如 "/"），其他指标传 null
     */
    private MetricResult fetchLatest(String metricName, String mountPoint) {
        return fetchLatest(metricName, mountPoint, null);
    }

    private MetricResult fetchLatest(String metricName, String mountPoint, ValueTransform transform) {
        try {
            Client client = getClient();
            String dimensions = "[{\"instanceId\":\"" + properties.getAliyunInstanceId() + "\"}]";
            DescribeMetricLastRequest request = new DescribeMetricLastRequest()
                    .setNamespace(CMS_NAMESPACE)
                    .setMetricName(metricName)
                    .setDimensions(dimensions);
            DescribeMetricLastResponse response = client.describeMetricLast(request);
            if (response.getBody() == null || !"200".equals(response.getBody().getCode())) {
                String code = response.getBody() != null ? response.getBody().getCode() : "null";
                return new MetricResult(null, "云监控返回码 " + code);
            }
            String datapoints = response.getBody().getDatapoints();
            if (datapoints == null || datapoints.isBlank()) {
                return new MetricResult(null, "云监控无数据点");
            }
            JsonNode arr = objectMapper.readTree(datapoints);
            if (!arr.isArray() || arr.isEmpty()) {
                return new MetricResult(null, "云监控无数据点");
            }
            // 取最后一条（最新）；磁盘指标按 mountPoint 过滤后取最后一条
            JsonNode chosen = null;
            java.util.LinkedHashSet<String> availableMountPoints = new java.util.LinkedHashSet<>();
            boolean hasMountPointField = false;
            for (JsonNode dp : arr) {
                String mp = dp.path("mountPoint").asText("");
                if (!mp.isEmpty()) {
                    hasMountPointField = true;
                    availableMountPoints.add(mp);
                }
                if (mountPoint == null) {
                    chosen = dp;
                } else if (!mp.isEmpty() && normalizeMountPoint(mp).equals(normalizeMountPoint(mountPoint))) {
                    chosen = dp;
                }
            }
            if (chosen == null && mountPoint != null && !hasMountPointField) {
                // Windows 云监控数据点可能不带 mountPoint 字段，直接取最新一条
                chosen = arr.get(arr.size() - 1);
                logger.info("云监控数据点不含 mountPoint 字段 [{}]，直接取最新数据点", metricName);
            }
            if (chosen == null) {
                logger.warn("云监控挂载点不匹配 [{}]: 期望 {}, 实际返回的挂载点: {}", metricName, mountPoint, availableMountPoints);
                return new MetricResult(null, "云监控无匹配挂载点(期望 " + mountPoint + ", 实际 " + availableMountPoints + ")");
            }
            Double v = firstDouble(chosen, "Average", "Maximum", "Value", "Minimum");
            if (v == null) {
                return new MetricResult(null, "数据点缺少数值字段");
            }
            double finalValue = transform != null ? transform.apply(v) : v;
            return new MetricResult(finalValue, null);
        } catch (Exception e) {
            logger.warn("云监控查询异常 [{}]: {}", metricName, e.getMessage());
            return new MetricResult(null, e.getMessage());
        }
    }

    private static Double firstDouble(JsonNode node, String... fields) {
        for (String f : fields) {
            JsonNode n = node.path(f);
            if (n.isNumber()) {
                return n.asDouble();
            }
            if (n.isTextual()) {
                try {
                    return Double.parseDouble(n.asText());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return null;
    }

    /** 归一化挂载点：统一斜杠、去掉末尾分隔符、忽略大小写，便于 "C:\" 与 "C:" 等写法互相匹配 */
    private static String normalizeMountPoint(String s) {
        if (s == null) {
            return "";
        }
        String t = s.trim().replace("/", "\\");
        while (t.endsWith("\\")) {
            t = t.substring(0, t.length() - 1);
        }
        return t.toLowerCase();
    }

    private Map<String, Object> buildMockSnapshot() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("mock", true);
        out.put("host", properties.getTargetHost());
        out.put("dataSource", "mock");
        putQueriedAtFields(out, Instant.now());
        out.put("cpuPercent", 23.5);
        out.put("cpuPercentError", null);
        out.put("memoryPercent", 61.2);
        out.put("memoryPercentError", null);
        out.put("load1", 1.42);
        out.put("load1Error", null);
        out.put("diskRootPercent", 48.0);
        out.put("diskRootPercentError", null);
        out.put("networkReceiveBps", 125000.0);
        out.put("networkReceiveBpsError", null);
        out.put("networkTransmitBps", 88000.0);
        out.put("networkTransmitBpsError", null);
        return out;
    }

    /**
     * {@code queriedAt}：UTC ISO；{@code queriedAtDisplay}/{@code queriedAtZone}：分项；
     * {@code queriedAtText}：已拼好的墙钟+时区，供前端直接展示。
     */
    private void putQueriedAtFields(Map<String, Object> out, Instant when) {
        out.put("queriedAt", when.toString());
        ZoneId z = properties.resolveDisplayZoneId();
        String wall = when.atZone(z).format(QUERIED_AT_DISPLAY);
        out.put("queriedAtDisplay", wall);
        out.put("queriedAtZone", z.getId());
        out.put("queriedAtText", wall + "（" + z.getId() + "）");
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}
