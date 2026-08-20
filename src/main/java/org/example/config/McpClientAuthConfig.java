package org.example.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.reactive.function.client.WebClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 为 Spring AI MCP 的 SSE 传输（WebClient）补充百炼托管 MCP 所需的 Authorization 头。
 * <p>
 * Spring AI 1.1.0 的 {@code spring.ai.mcp.client.sse.connections} 仅支持 url / sse-endpoint
 * 两项，无法直接配置请求头；百炼托管 MCP（如高德地图 amap-maps）要求
 * {@code Authorization: Bearer <百炼 API-KEY>}，否则返回 InvalidApiKey。
 * 这里通过 {@link WebClientCustomizer} 给 Spring Boot 托管的 WebClient.Builder
 * 统一加上默认头（当前项目仅 MCP SSE 使用 WebClient，无副作用）。
 */
@Configuration
public class McpClientAuthConfig {

    @Bean
    public WebClientCustomizer mcpAuthorizationWebClientCustomizer(
            @Value("${spring.ai.dashscope.api-key:}") String dashscopeApiKey) {
        return builder -> {
            if (dashscopeApiKey != null && !dashscopeApiKey.isBlank()) {
                builder.defaultHeader("Authorization", "Bearer " + dashscopeApiKey);
            }
        };
    }
}
