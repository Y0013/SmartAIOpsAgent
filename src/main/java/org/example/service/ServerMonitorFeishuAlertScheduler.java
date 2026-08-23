package org.example.service;

import org.example.config.FeishuAlertProperties;
import org.example.config.ServerMonitorProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/**
 * 定时检查课题组目标服务器根分区磁盘使用率与内存使用率，超阈值经飞书 Webhook 告警；
 * 磁盘单次超阈值即告警，内存需连续 {@code consecutive-over-samples} 次超阈值（过滤瞬时尖峰）；
 * 同一主机同一告警键 24h 内不重复推送。
 */
@Component
public class ServerMonitorFeishuAlertScheduler {

    private static final Logger logger = LoggerFactory.getLogger(ServerMonitorFeishuAlertScheduler.class);
    private static final String ALERT_KEY_DISK_ROOT = "disk-root-critical";
    private static final String ALERT_KEY_MEMORY_HIGH = "memory-high-critical";
    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.of("Asia/Shanghai"));

    private final FeishuAlertProperties alertProperties;
    private final ServerMonitorProperties monitorProperties;
    private final ServerMonitorService serverMonitorService;
    private final FeishuNotificationService feishuNotificationService;
    private final AlertCooldownStore cooldownStore;

    /** 内存连续超阈值次数（低于阈值或指标缺失时归零）；非持久化，重启后重新累计 */
    private int memoryOverStreak = 0;

    public ServerMonitorFeishuAlertScheduler(
            FeishuAlertProperties alertProperties,
            ServerMonitorProperties monitorProperties,
            ServerMonitorService serverMonitorService,
            FeishuNotificationService feishuNotificationService,
            AlertCooldownStore cooldownStore) {
        this.alertProperties = alertProperties;
        this.monitorProperties = monitorProperties;
        this.serverMonitorService = serverMonitorService;
        this.feishuNotificationService = feishuNotificationService;
        this.cooldownStore = cooldownStore;
    }

    @PostConstruct
    public void init() {
        cooldownStore.configureStateFile(alertProperties.getStateFile());
        if (alertProperties.isConfigured()) {
            logger.info("飞书磁盘/内存告警已启用：磁盘阈值 {}%，内存阈值 {}%（连续 {} 次），巡检 {}s，冷却 {}h",
                    alertProperties.getDiskThresholdPercent(),
                    alertProperties.getMemoryThresholdPercent(),
                    alertProperties.getConsecutiveOverSamples(),
                    alertProperties.getCheckIntervalSeconds(),
                    alertProperties.getCooldownHours());
        }
    }

    /** 应用就绪后立即巡检一次（不等到 5 分钟间隔）；仍需云监控可达且磁盘/内存超阈值。 */
    @EventListener(ApplicationReadyEvent.class)
    public void checkOnStartup() {
        if (!alertProperties.isConfigured()) {
            return;
        }
        logger.info("飞书磁盘/内存告警：应用已就绪，执行启动后首次巡检");
        checkMetricsAndAlert();
    }

    @Scheduled(fixedDelayString = "${server-monitor.feishu-alert.check-interval-seconds:300}000",
            initialDelayString = "${server-monitor.feishu-alert.check-interval-seconds:300}000")
    public synchronized void checkMetricsAndAlert() {
        if (!alertProperties.isConfigured()) {
            return;
        }
        if (!monitorProperties.isEnabled()) {
            return;
        }

        Map<String, Object> snap;
        try {
            snap = serverMonitorService.snapshot();
        } catch (Exception e) {
            logger.warn("飞书告警巡检：拉取监控快照失败: {}", e.getMessage());
            return;
        }

        if (!Boolean.TRUE.equals(snap.get("ok"))) {
            logger.warn("飞书告警巡检：监控快照 ok=false，未推送（{}）", snap.get("error"));
            return;
        }
        if (alertProperties.isSkipMockSnapshot() && Boolean.TRUE.equals(snap.get("mock"))) {
            logger.info("飞书告警巡检：当前为 mock 快照，跳过推送");
            return;
        }

        checkDisk(snap);
        checkMemory(snap);
    }

    private void checkDisk(Map<String, Object> snap) {
        Double diskPercent = asDouble(snap.get("diskRootPercent"));
        if (diskPercent == null) {
            Object err = snap.get("diskRootPercentError");
            logger.warn("飞书告警巡检：未获取到 diskRootPercent，未推送。原因: {}。请确认云监控凭据与实例 ID 配置正确", err);
            return;
        }

        double threshold = alertProperties.getDiskThresholdPercent();
        if (diskPercent < threshold) {
            logger.info("飞书告警巡检：磁盘 {}% 未达阈值 ≥{}%，不推送", diskPercent, threshold);
            return;
        }

        String alertKey = ALERT_KEY_DISK_ROOT + ":" + monitorProperties.getTargetHost();
        if (!cooldownStore.tryAcquire(alertKey, alertProperties.cooldownDuration())) {
            Instant last = cooldownStore.lastSentAt(alertKey);
            logger.info("飞书磁盘告警仍在冷却期（上次 {}），24h 内不重复推送", last);
            return;
        }

        String host = String.valueOf(snap.getOrDefault("host", monitorProperties.getTargetHost()));
        String queriedAt = String.valueOf(snap.getOrDefault("queriedAtText", TIME_FMT.format(Instant.now())));
        String message = buildDiskAlertMessage(host, diskPercent, queriedAt,
                alertProperties.getDiskThresholdPercent(), alertProperties.getCooldownHours());

        if (feishuNotificationService.sendText(message)) {
            cooldownStore.markSent(alertKey);
            logger.info("飞书磁盘告警已推送：host={} disk={}%", host, diskPercent);
        } else {
            logger.warn("飞书磁盘告警发送失败（未进入冷却期，下次巡检将重试）");
        }
    }

    /**
     * 内存告警：与磁盘共用同一次云监控快照（{@code memoryPercent} 来自 memory_usedutilization，
     * 依赖 ECS 云监控插件，与磁盘空间利用率同源）。连续 {@code consecutiveOverSamples} 次
     * 超阈值才推送，避免 GC/突发流量等瞬时尖峰误报；成功推送或恢复正常后连击清零。
     */
    private void checkMemory(Map<String, Object> snap) {
        Double memoryPercent = asDouble(snap.get("memoryPercent"));
        if (memoryPercent == null) {
            memoryOverStreak = 0;
            Object err = snap.get("memoryPercentError");
            logger.warn("飞书告警巡检：未获取到 memoryPercent，本轮跳过内存告警。原因: {}。请确认 ECS 已安装云监控插件", err);
            return;
        }

        double threshold = alertProperties.getMemoryThresholdPercent();
        if (memoryPercent < threshold) {
            if (memoryOverStreak > 0) {
                logger.info("飞书告警巡检：内存 {}% 已回落至阈值 ≥{}% 以下（此前连续超阈 {} 次），连击清零",
                        memoryPercent, threshold, memoryOverStreak);
            } else {
                logger.info("飞书告警巡检：内存 {}% 未达阈值 ≥{}%，不推送", memoryPercent, threshold);
            }
            memoryOverStreak = 0;
            return;
        }

        memoryOverStreak++;
        int required = alertProperties.getConsecutiveOverSamples();
        if (memoryOverStreak < required) {
            logger.info("飞书告警巡检：内存 {}% ≥{}%（连续 {}/{} 次），暂不推送",
                    memoryPercent, threshold, memoryOverStreak, required);
            return;
        }

        String alertKey = ALERT_KEY_MEMORY_HIGH + ":" + monitorProperties.getTargetHost();
        if (!cooldownStore.tryAcquire(alertKey, alertProperties.cooldownDuration())) {
            Instant last = cooldownStore.lastSentAt(alertKey);
            logger.info("飞书内存告警仍在冷却期（上次 {}），24h 内不重复推送", last);
            return;
        }

        String host = String.valueOf(snap.getOrDefault("host", monitorProperties.getTargetHost()));
        String queriedAt = String.valueOf(snap.getOrDefault("queriedAtText", TIME_FMT.format(Instant.now())));
        String message = buildMemoryAlertMessage(host, memoryPercent, queriedAt,
                threshold, required, alertProperties.getCooldownHours());

        if (feishuNotificationService.sendText(message)) {
            cooldownStore.markSent(alertKey);
            memoryOverStreak = 0;
            logger.info("飞书内存告警已推送：host={} memory={}%", host, memoryPercent);
        } else {
            logger.warn("飞书内存告警发送失败（未进入冷却期，下次巡检将重试）");
        }
    }

    private static String buildDiskAlertMessage(String host, double diskPercent, String queriedAt,
                                                double threshold, int cooldownHours) {
        return "【服务器告警】根分区磁盘使用率过高\n"
                + "主机: " + host + "\n"
                + "磁盘已用: " + String.format("%.1f", diskPercent) + "%（阈值 ≥" + threshold + "%）\n"
                + "查询时间: " + queriedAt + "\n"
                + "请尽快清理日志/缓存或扩容，可参考知识库 disk_high_usage.md。\n"
                + "（本条告警后 " + cooldownHours + " 小时内不再重复推送）";
    }

    private static String buildMemoryAlertMessage(String host, double memoryPercent, String queriedAt,
                                                  double threshold, int consecutiveSamples, int cooldownHours) {
        return "【服务器告警】内存使用率过高（已连续 " + consecutiveSamples + " 次巡检超阈值）\n"
                + "主机: " + host + "\n"
                + "内存使用率: " + String.format("%.1f", memoryPercent) + "%（阈值 ≥" + threshold + "%）\n"
                + "查询时间: " + queriedAt + "\n"
                + "请排查高内存进程（top -o %MEM / docker stats），必要时重启服务、加 swap 或升配，"
                + "可参考知识库 memory_high_usage.md。\n"
                + "（本条告警后 " + cooldownHours + " 小时内不再重复推送）";
    }

    private static Double asDouble(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(v));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
