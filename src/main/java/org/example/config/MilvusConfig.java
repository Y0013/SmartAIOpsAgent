package org.example.config;

import io.milvus.client.MilvusServiceClient;
import org.example.client.MilvusClientFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import jakarta.annotation.PreDestroy;

/**
 * Milvus 配置类
 * 负责创建和管理 MilvusServiceClient Bean
 */
@Configuration
public class MilvusConfig {

    private static final Logger logger = LoggerFactory.getLogger(MilvusConfig.class);

    @Autowired
    private MilvusClientFactory milvusClientFactory;

    private MilvusServiceClient milvusClient;

    /** 最大尝试次数(首次失败常为 Zilliz 免费版集群冷启动未唤醒,重试即可) */
    private static final int MAX_ATTEMPTS = 3;

    /** 重试间隔(毫秒):留给集群唤醒的时间 */
    private static final long RETRY_INTERVAL_MS = 20_000L;

    /**
     * 创建 MilvusServiceClient Bean
     * 
     * @return MilvusServiceClient 实例
     */
    @Bean
    public MilvusServiceClient milvusServiceClient() {
        logger.info("正在初始化 Milvus 客户端...");
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                milvusClient = milvusClientFactory.createClient();
                logger.info("Milvus 客户端初始化完成");
                return milvusClient;
            } catch (RuntimeException e) {
                if (attempt == MAX_ATTEMPTS) {
                    throw e;
                }
                logger.warn("Milvus 连接失败(第 {}/{} 次尝试),可能是集群冷启动尚未唤醒,{} 秒后重试: {}",
                        attempt, MAX_ATTEMPTS, RETRY_INTERVAL_MS / 1000, e.getMessage());
                try {
                    Thread.sleep(RETRY_INTERVAL_MS);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
        // 不可达:循环内必然 return 或 throw
        throw new IllegalStateException("Milvus 客户端初始化失败");
    }

    /**
     * 应用关闭时清理资源
     */
    @PreDestroy
    public void cleanup() {
        if (milvusClient != null) {
            logger.info("正在关闭 Milvus 客户端连接...");
            milvusClient.close();
            logger.info("Milvus 客户端连接已关闭");
        }
    }
}
