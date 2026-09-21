package org.example.agent.tool;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import org.example.service.ServerMonitorService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 活动告警查询工具
 * 基于阿里云云监控实时指标按阈值生成活动告警（CPU/内存/磁盘/负载），
 * 云监控不可用时降级为 Mock 告警，保证 AI Ops 始终有输入。
 */
@Component
public class QueryMetricsTools {

    private static final Logger logger = LoggerFactory.getLogger(QueryMetricsTools.class);

    /** 工具名常量，用于动态构建提示词 */
    public static final String TOOL_QUERY_PROMETHEUS_ALERTS = "queryPrometheusAlerts";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private ServerMonitorService serverMonitorService;
    //是否启用 Mock 模式
    @Value("${prometheus.mock-enabled:false}")
    private boolean mockEnabled;

    /** 真实查询失败时，仍返回演示告警 JSON，避免 AI Ops 无输入 */
    @Value("${prometheus.fallback-mock-on-error:true}")
    private boolean fallbackMockOnError;

    /**
     * 查询当前活动告警：拉取云监控实时快照，按阈值（CPU≥80%、内存≥85%、磁盘≥90%、负载≥3）生成告警列表。
     */
    @Tool(description = "Query **active/firing alerts** derived from live cloud-monitor metrics (CPU/RAM/disk/load thresholds). "
            + "This is NOT the same as the instant host resource snapshot; for that use getLabServerRuntimeSnapshot. "
            + "Use queryPrometheusAlerts when the user asks about firing alerts, alert storms, or alert-level status—not for instant host resource percentages.")
    public String queryPrometheusAlerts() {
        logger.info("开始查询活动告警, Mock模式: {}, 失败降级Mock: {}", mockEnabled, fallbackMockOnError);

        try {
            if (mockEnabled) {
                List<SimplifiedAlert> simplifiedAlerts = buildMockAlerts();
                logger.info("使用 Mock 数据，返回 {} 个模拟告警", simplifiedAlerts.size());
                return buildSuccessJson(simplifiedAlerts,
                        String.format("成功检索到 %d 个活动告警（Mock）", simplifiedAlerts.size()));
            }

            try {
                List<SimplifiedAlert> alerts = deriveAlertsFromSnapshot();
                return buildSuccessJson(alerts,
                        alerts.isEmpty()
                                ? "当前无活动告警，各项指标均在阈值内"
                                : String.format("成功检索到 %d 个活动告警", alerts.size()));
            } catch (Exception inner) {
                if (fallbackMockOnError) {
                    List<SimplifiedAlert> fallback = buildMockAlerts();
                    logger.warn("云监控告警推导失败，已降级为 Mock 告警: {}", inner.getMessage());
                    return buildSuccessJson(fallback,
                            String.format("云监控不可达或解析失败，已使用演示告警（%d 条）。原因: %s",
                                    fallback.size(), inner.getMessage()));
                }
                logger.error("查询活动告警失败", inner);
                return buildErrorResponse("查询失败", inner.getMessage());
            }
        } catch (Exception e) {
            logger.error("查询活动告警失败", e);
            return buildErrorResponse("查询失败", e.getMessage());
        }
    }

    /** 依据云监控实时快照按阈值推导活动告警 */
    private List<SimplifiedAlert> deriveAlertsFromSnapshot() {
        Map<String, Object> snap = serverMonitorService.snapshot();
        if (!Boolean.TRUE.equals(snap.get("ok"))) {
            throw new IllegalStateException("监控快照不可用: " + snap.get("error"));
        }
        if (Boolean.TRUE.equals(snap.get("mock"))) {
            throw new IllegalStateException("当前为 mock 快照，无法推导真实告警");
        }
        List<SimplifiedAlert> alerts = new ArrayList<>();
        String now = Instant.now().toString();

        addThresholdAlert(alerts, snap, "cpuPercent", 80, "HighCPUUsage",
                "服务器 CPU 使用率持续超过 80%", now);
        addThresholdAlert(alerts, snap, "memoryPercent", 85, "HighMemoryUsage",
                "服务器内存使用率持续超过 85%，可能存在内存泄漏风险", now);
        addThresholdAlert(alerts, snap, "diskRootPercent", 90, "HighDiskUsage",
                "服务器根分区磁盘使用率超过 90%，请尽快清理或扩容", now);
        addThresholdAlert(alerts, snap, "load1", 3, "HighLoad",
                "服务器 1 分钟平均负载超过 3，请关注进程排队情况", now);
        return alerts;
    }
    //添加阈值告警到列表
    private void addThresholdAlert(List<SimplifiedAlert> alerts, Map<String, Object> snap,
                                   String metricKey, double threshold, String alertName,
                                   String description, String activeAt) {
        Object v = snap.get(metricKey);
        if (!(v instanceof Number n) || n.doubleValue() < threshold) {
            return;
        }
        SimplifiedAlert alert = new SimplifiedAlert();
        alert.setAlertName(alertName);
        alert.setDescription(description + "，当前值为 " + String.format("%.1f", n.doubleValue()) + "。"
                + "实例: " + snap.getOrDefault("host", "unknown"));
        alert.setState("firing");
        alert.setActiveAt(activeAt);
        alert.setDuration(calculateDuration(activeAt));
        alerts.add(alert);
    }

    private String buildSuccessJson(List<SimplifiedAlert> simplifiedAlerts, String message) throws JsonProcessingException {
        PrometheusAlertsOutput output = new PrometheusAlertsOutput();
        output.setSuccess(true);
        output.setAlerts(simplifiedAlerts);
        output.setMessage(message);
        String jsonResult = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(output);
        logger.info("告警查询完成: 找到 {} 个告警", simplifiedAlerts.size());
        return jsonResult;
    }
    
    /**
     * 构建 Mock 告警数据
     * 与 aiops-docs 文档中的告警类型对应：
     * - HighCPUUsage: CPU使用率过高
     * - HighMemoryUsage: 内存使用率过高
     * - HighDiskUsage: 磁盘使用率过高
     * - ServiceUnavailable: 服务不可用
     * - SlowResponse: 响应时间过长
     */
    private List<SimplifiedAlert> buildMockAlerts() {
        List<SimplifiedAlert> alerts = new ArrayList<>();
        Instant now = Instant.now();
        
        // 告警1: CPU使用率过高 - 持续约25分钟
        SimplifiedAlert cpuAlert = new SimplifiedAlert();
        cpuAlert.setAlertName("HighCPUUsage");
        cpuAlert.setDescription("服务 payment-service 的 CPU 使用率持续超过 80%，当前值为 92%。" +
                "实例: pod-payment-service-7d8f9c6b5-x2k4m，命名空间: production");
        cpuAlert.setState("firing");
        Instant cpuActiveAt = now.minus(25, ChronoUnit.MINUTES);
        cpuAlert.setActiveAt(cpuActiveAt.toString());
        cpuAlert.setDuration(calculateDuration(cpuActiveAt.toString()));
        alerts.add(cpuAlert);
        
        // 告警2: 内存使用率过高 - 持续约15分钟
        SimplifiedAlert memoryAlert = new SimplifiedAlert();
        memoryAlert.setAlertName("HighMemoryUsage");
        memoryAlert.setDescription("服务 order-service 的内存使用率持续超过 85%，当前值为 91%。" +
                "JVM堆内存使用: 3.8GB/4GB，可能存在内存泄漏风险。" +
                "实例: pod-order-service-5c7d8e9f1-m3n2p，命名空间: production");
        memoryAlert.setState("firing");
        Instant memoryActiveAt = now.minus(15, ChronoUnit.MINUTES);
        memoryAlert.setActiveAt(memoryActiveAt.toString());
        memoryAlert.setDuration(calculateDuration(memoryActiveAt.toString()));
        alerts.add(memoryAlert);
        
        // 告警3: 响应时间过长 - 持续约10分钟
        SimplifiedAlert slowAlert = new SimplifiedAlert();
        slowAlert.setAlertName("SlowResponse");
        slowAlert.setDescription("服务 user-service 的 P99 响应时间持续超过 3 秒，当前值为 4.2 秒。" +
                "受影响接口: /api/v1/users/profile, /api/v1/users/orders。" +
                "可能原因：数据库慢查询或下游服务延迟");
        slowAlert.setState("firing");
        Instant slowActiveAt = now.minus(10, ChronoUnit.MINUTES);
        slowAlert.setActiveAt(slowActiveAt.toString());
        slowAlert.setDuration(calculateDuration(slowActiveAt.toString()));
        alerts.add(slowAlert);
        
        return alerts;
    }
    
    /**
     * 计算从 activeAt 到现在的持续时间
     */
    private String calculateDuration(String activeAtStr) {
        try {
            Instant activeAt = Instant.parse(activeAtStr);
            Duration duration = Duration.between(activeAt, Instant.now());
            
            long hours = duration.toHours();
            long minutes = duration.toMinutes() % 60;
            long seconds = duration.getSeconds() % 60;
            
            if (hours > 0) {
                return String.format("%dh%dm%ds", hours, minutes, seconds);
            } else if (minutes > 0) {
                return String.format("%dm%ds", minutes, seconds);
            } else {
                return String.format("%ds", seconds);
            }
        } catch (Exception e) {
            logger.warn("解析时间失败: {}", activeAtStr, e);
            return "unknown";
        }
    }
    
    /**
     * 构建错误响应
     */
    private String buildErrorResponse(String message, String error) {
        try {
            PrometheusAlertsOutput output = new PrometheusAlertsOutput();
            output.setSuccess(false);
            output.setMessage(message);
            output.setError(error);
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(output);
        } catch (Exception e) {
            return String.format("{\"success\":false,\"message\":\"%s\",\"error\":\"%s\"}", message, error);
        }
    }
    
    // ==================== 数据模型 ====================

    /**
     * 简化的告警信息
     */
    @Data
    public static class SimplifiedAlert {
        @JsonProperty("alert_name")
        private String alertName;
        
        @JsonProperty("description")
        private String description;
        
        @JsonProperty("state")
        private String state;
        
        @JsonProperty("active_at")
        private String activeAt;
        
        @JsonProperty("duration")
        private String duration;
    }
    
    /**
     * 告警查询输出
     */
    @Data
    public static class PrometheusAlertsOutput {
        @JsonProperty("success")
        private boolean success;
        
        @JsonProperty("alerts")
        private List<SimplifiedAlert> alerts;
        
        @JsonProperty("message")
        private String message;
        
        @JsonProperty("error")
        private String error;
    }
}
