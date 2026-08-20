package org.example.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.ZoneId;

/**
 * 服务器监控：通过阿里云云监控 API 即时查询 ECS 主机指标。
 */
@Component
@ConfigurationProperties(prefix = "server-monitor")
public class ServerMonitorProperties {

    private boolean enabled = true;

    /** 无云监控凭据或联调时返回模拟数据 */
    private boolean mockEnabled = false;

    /** 目标主机 IP，用于展示主机名 */
    private String targetHost = "47.95.37.245";

    /**
     * 覆盖自动生成的 instance 正则；留空则使用 {@code targetHost} 转义为 {@code 47\.95\.37\.245:.*}
     */
    private String instanceRegex = "";

    // ===== 阿里云云监控配置 =====

    /** 阿里云 AccessKey ID（建议放 application-local.yml 或环境变量） */
    private String aliyunAccessKeyId = "";

    /** 阿里云 AccessKey Secret（建议放 application-local.yml 或环境变量） */
    private String aliyunAccessKeySecret = "";

    /** ECS 所在地域，如 cn-beijing */
    private String aliyunRegion = "cn-beijing";

    /** ECS 实例 ID，如 i-2ze4dku181xnep8zrrj1Z */
    private String aliyunInstanceId = "";

    /** 弹层内自动刷新间隔（秒），0 表示仅手动刷新 */
    private int refreshSeconds = 10;

    /**
     * 弹层「查询时间」展示用 IANA 时区（与 UTC 的 {@code queriedAt} 配套）。默认东八区；
     * 若 JVM 已设 {@code user.timezone} 且希望跟系统走，可改为 {@code system} 使用 {@link ZoneId#systemDefault()}。
     */
    private String displayTimezone = "Asia/Shanghai";

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isMockEnabled() {
        return mockEnabled;
    }

    public void setMockEnabled(boolean mockEnabled) {
        this.mockEnabled = mockEnabled;
    }

    public String getTargetHost() {
        return targetHost;
    }

    public void setTargetHost(String targetHost) {
        this.targetHost = targetHost != null ? targetHost.trim() : "";
    }

    public String getInstanceRegex() {
        return instanceRegex;
    }

    public void setInstanceRegex(String instanceRegex) {
        this.instanceRegex = instanceRegex != null ? instanceRegex.trim() : "";
    }

    public String getAliyunAccessKeyId() {
        return aliyunAccessKeyId;
    }

    public void setAliyunAccessKeyId(String aliyunAccessKeyId) {
        this.aliyunAccessKeyId = aliyunAccessKeyId != null ? aliyunAccessKeyId.trim() : "";
    }

    public String getAliyunAccessKeySecret() {
        return aliyunAccessKeySecret;
    }

    public void setAliyunAccessKeySecret(String aliyunAccessKeySecret) {
        this.aliyunAccessKeySecret = aliyunAccessKeySecret != null ? aliyunAccessKeySecret.trim() : "";
    }

    public String getAliyunRegion() {
        return aliyunRegion;
    }

    public void setAliyunRegion(String aliyunRegion) {
        this.aliyunRegion = aliyunRegion != null ? aliyunRegion.trim() : "cn-beijing";
    }

    public String getAliyunInstanceId() {
        return aliyunInstanceId;
    }

    public void setAliyunInstanceId(String aliyunInstanceId) {
        this.aliyunInstanceId = aliyunInstanceId != null ? aliyunInstanceId.trim() : "";
    }

    /** 是否已配置云监控凭据与实例 */
    public boolean isCloudMonitorConfigured() {
        return aliyunAccessKeyId != null && !aliyunAccessKeyId.isEmpty()
                && aliyunAccessKeySecret != null && !aliyunAccessKeySecret.isEmpty()
                && aliyunInstanceId != null && !aliyunInstanceId.isEmpty();
    }

    public int getRefreshSeconds() {
        return refreshSeconds;
    }

    public void setRefreshSeconds(int refreshSeconds) {
        this.refreshSeconds = refreshSeconds;
    }

    public String getDisplayTimezone() {
        return displayTimezone;
    }

    public void setDisplayTimezone(String displayTimezone) {
        this.displayTimezone = displayTimezone;
    }

    /** 用于格式化 {@code queriedAtDisplay}；{@code system} 表示 {@link ZoneId#systemDefault()} */
    public ZoneId resolveDisplayZoneId() {
        String raw = displayTimezone == null ? "" : displayTimezone.trim();
        if (raw.isEmpty() || "system".equalsIgnoreCase(raw)) {
            return ZoneId.systemDefault();
        }
        try {
            return ZoneId.of(raw);
        } catch (Exception e) {
            return ZoneId.of("Asia/Shanghai");
        }
    }

    /** 云监控实例过滤正则 */
    public String resolvedInstanceRegex() {
        if (instanceRegex != null && !instanceRegex.isBlank()) {
            return instanceRegex;
        }
        String h = targetHost == null ? "" : targetHost.trim();
        if (h.isEmpty()) {
            return ".*";
        }
        return h.replace(".", "\\.") + ":.*";
    }
}
