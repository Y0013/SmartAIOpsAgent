package org.example.service;

import com.alibaba.dashscope.embeddings.TextEmbedding;
import com.alibaba.dashscope.embeddings.TextEmbeddingParam;
import com.alibaba.dashscope.embeddings.TextEmbeddingResult;
import com.alibaba.dashscope.embeddings.TextEmbeddingOutput;
import com.alibaba.dashscope.embeddings.TextEmbeddingResultItem;
import com.alibaba.dashscope.exception.NoApiKeyException;
import com.alibaba.dashscope.utils.Constants;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import jakarta.annotation.PostConstruct;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 向量嵌入服务
 * 默认使用阿里云 DashScope Text Embedding API；
 * 配置 embedding.provider=openai 时切换到任意 OpenAI 兼容端点（如硅基流动 BAAI/bge-m3）。
 * 注意：更换 embedding 模型后向量空间改变，必须重建全量索引（重启自动重建 aiops-docs，
 * 会话级上传需重新上传），且新模型维度须与 Milvus 集合维度一致（当前 1024）。
 */
@Service
public class VectorEmbeddingService {

    private static final Logger logger = LoggerFactory.getLogger(VectorEmbeddingService.class);

    @Value("${dashscope.api.key}")
    private String apiKey;

    @Value("${dashscope.embedding.model}")
    private String model;

    /** dashscope（默认）或 openai（任意 OpenAI 兼容端点） */
    @Value("${embedding.provider:dashscope}")
    private String provider;

    @Value("${embedding.openai.base-url:https://api.siliconflow.cn}")
    private String openAiBaseUrl;

    @Value("${embedding.openai.api-key:}")
    private String openAiApiKey;

    @Value("${embedding.openai.model:BAAI/bge-m3}")
    private String openAiModel;

    private TextEmbedding textEmbedding;
    private final RestClient restClient = RestClient.builder().build();
    private final ObjectMapper objectMapper = new ObjectMapper();

    private boolean useOpenAiCompatible() {
        return "openai".equalsIgnoreCase(provider == null ? "" : provider.trim());
    }

    @PostConstruct
    public void init() {
        if (useOpenAiCompatible()) {
            if (openAiApiKey == null || openAiApiKey.isBlank()) {
                throw new IllegalStateException("embedding.provider=openai 但未配置 embedding.openai.api-key");
            }
            logger.info("Embedding 服务初始化完成（OpenAI 兼容模式）: {} @ {}", openAiModel, openAiBaseUrl);
            return;
        }
        // 验证 API Key
        if (apiKey == null || apiKey.trim().isEmpty() || apiKey.equals("your-api-key-here")) {
            logger.error("API Key 未正确配置！当前值: {}", apiKey);
            throw new IllegalStateException("请设置环境变量 DASHSCOPE_API_KEY 或在 application.yml 中配置正确的 API Key");
        }

        // 打印 API Key 前缀用于调试（不打印完整 Key 保证安全）
        String maskedKey = apiKey.length() > 8 ?
            apiKey.substring(0, 8) + "..." + apiKey.substring(apiKey.length() - 4) :
            "***";
        logger.info("API Key 已加载: {}", maskedKey);

        // 设置全局 API Key（确保设置成功）
        Constants.apiKey = apiKey;

        // 验证 API Key 是否设置成功
        if (Constants.apiKey == null || Constants.apiKey.isEmpty()) {
            logger.error("Constants.apiKey 设置失败！");
            throw new IllegalStateException("API Key 设置到 Constants 失败");
        }

        logger.info("Constants.apiKey 已设置: {}", Constants.apiKey.substring(0, Math.min(8, Constants.apiKey.length())) + "...");

        // 创建 TextEmbedding 实例
        textEmbedding = new TextEmbedding();

        logger.info("阿里云 DashScope Embedding 服务初始化完成，模型: {}", model);
    }

    /**
     * 生成向量嵌入
     * 调用阿里云 DashScope Text Embedding API
     * 
     * @param content 文本内容
     * @return 向量嵌入（浮点数列表）
     */
    public List<Float> generateEmbedding(String content) {
        try {
            if (content == null || content.trim().isEmpty()) {
                logger.warn("内容为空，无法生成向量");
                throw new IllegalArgumentException("内容不能为空");
            }

            if (useOpenAiCompatible()) {
                List<List<Float>> out = embedViaOpenAiCompatible(Collections.singletonList(content));
                logger.info("成功生成向量嵌入(OpenAI兼容), 内容长度: {} 字符, 向量维度: {}",
                        content.length(), out.get(0).size());
                return out.get(0);
            }

            logger.debug("开始生成向量嵌入, 内容长度: {} 字符", content.length());
            
            // 确保 API Key 已设置（防止被其他地方覆盖）
            if (Constants.apiKey == null || Constants.apiKey.isEmpty()) {
                logger.warn("检测到 Constants.apiKey 为空，重新设置");
                Constants.apiKey = apiKey;
            }
            
            logger.debug("调用 API 前 Constants.apiKey: {}", 
                Constants.apiKey != null ? Constants.apiKey.substring(0, Math.min(8, Constants.apiKey.length())) + "..." : "null");

            // 构建请求参数
            TextEmbeddingParam param = TextEmbeddingParam
                    .builder()
                    .model(model)
                    .texts(Collections.singletonList(content))
                    .build();

            // 调用 API
            TextEmbeddingResult result = textEmbedding.call(param);

            // 检查结果
            List<Float> floatEmbedding = getFloats(result);

            logger.info("成功生成向量嵌入, 内容长度: {} 字符, 向量维度: {}", 
                content.length(), floatEmbedding.size());

            return floatEmbedding;

        } catch (NoApiKeyException e) {
            logger.error("API Key 未设置或无效", e);
            throw new RuntimeException("API Key 未设置，请配置 dashscope.api.key", e);
        } catch (Exception e) {
            logger.error("生成向量嵌入失败, 内容长度: {}", content != null ? content.length() : 0, e);
            throw new RuntimeException("生成向量嵌入失败: " + e.getMessage(), e);
        }
    }

    @NotNull
    private static List<Float> getFloats(TextEmbeddingResult result) {
        if (result == null || result.getOutput() == null || result.getOutput().getEmbeddings() == null) {
            throw new RuntimeException("DashScope API 返回空结果");
        }

        TextEmbeddingOutput output = result.getOutput();
        List<TextEmbeddingResultItem> embeddings = output.getEmbeddings();

        if (embeddings.isEmpty()) {
            throw new RuntimeException("DashScope API 返回空向量列表");
        }

        // 获取第一个文本的向量
        List<Double> embeddingDoubles = embeddings.get(0).getEmbedding();

        // 转换为 List<Float>
        List<Float> floatEmbedding = new ArrayList<>(embeddingDoubles.size());
        for (Double value : embeddingDoubles) {
            floatEmbedding.add(value.floatValue());
        }
        return floatEmbedding;
    }

    /**
     * 批量生成向量嵌入
     * 
     * @param contents 文本内容列表
     * @return 向量嵌入列表
     */
    public List<List<Float>> generateEmbeddings(List<String> contents) {
        try {
            if (contents == null || contents.isEmpty()) {
                logger.warn("内容列表为空，无法生成向量");
                return Collections.emptyList();
            }

            if (useOpenAiCompatible()) {
                List<List<Float>> out = embedViaOpenAiCompatible(contents);
                logger.info("成功批量生成向量嵌入(OpenAI兼容), 数量: {}, 维度: {}",
                        out.size(), out.isEmpty() ? 0 : out.get(0).size());
                return out;
            }

            logger.info("开始批量生成向量嵌入, 数量: {}", contents.size());
            
            // 确保 API Key 已设置
            if (Constants.apiKey == null || Constants.apiKey.isEmpty()) {
                logger.warn("检测到 Constants.apiKey 为空，重新设置");
                Constants.apiKey = apiKey;
            }

            // 构建请求参数 - 批量输入
            TextEmbeddingParam param = TextEmbeddingParam
                    .builder()
                    .model(model)
                    .texts(contents)
                    .build();

            // 调用 API
            TextEmbeddingResult result = textEmbedding.call(param);

            // 检查结果
            if (result == null || result.getOutput() == null || result.getOutput().getEmbeddings() == null) {
                throw new RuntimeException("批量 DashScope API 返回空结果");
            }

            List<TextEmbeddingResultItem> embeddingItems = result.getOutput().getEmbeddings();
            
            if (embeddingItems.isEmpty()) {
                throw new RuntimeException("批量 DashScope API 返回空向量列表");
            }

            // 转换结果
            List<List<Float>> embeddings = new ArrayList<>();
            for (TextEmbeddingResultItem item : embeddingItems) {
                List<Double> embeddingDoubles = item.getEmbedding();
                List<Float> embedding = new ArrayList<>(embeddingDoubles.size());
                for (Double value : embeddingDoubles) {
                    embedding.add(value.floatValue());
                }
                embeddings.add(embedding);
            }

            logger.info("成功批量生成向量嵌入, 数量: {}, 维度: {}", 
                embeddings.size(), 
                embeddings.isEmpty() ? 0 : embeddings.get(0).size());

            return embeddings;

        } catch (NoApiKeyException e) {
            logger.error("批量调用时 API Key 未设置或无效", e);
            throw new RuntimeException("API Key 未设置，请配置 dashscope.api.key", e);
        } catch (Exception e) {
            logger.error("批量生成向量嵌入失败", e);
            throw new RuntimeException("批量生成向量嵌入失败: " + e.getMessage(), e);
        }
    }

    /**
     * 生成查询向量
     *
     * @param query 查询文本
     * @return 向量嵌入
     */
    public List<Float> generateQueryVector(String query) {
        return generateEmbedding(query);
    }

    /**
     * 调用 OpenAI 兼容端点（POST {base-url}/v1/embeddings）批量生成向量。
     * 响应格式：{"data":[{"index":0,"embedding":[...]}]}；按 index 排序保证与输入顺序一致。
     */
    private List<List<Float>> embedViaOpenAiCompatible(List<String> contents) {
        try {
            Map<String, Object> req = new LinkedHashMap<>();
            req.put("model", openAiModel);
            req.put("input", contents);
            String body = objectMapper.writeValueAsString(req);

            String base = openAiBaseUrl.endsWith("/")
                    ? openAiBaseUrl.substring(0, openAiBaseUrl.length() - 1)
                    : openAiBaseUrl;
            String responseBody = restClient.post()
                    .uri(base + "/v1/embeddings")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + openAiApiKey)
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .body(body)
                    .retrieve()
                    .body(String.class);

            if (responseBody == null || responseBody.isBlank()) {
                throw new IllegalStateException("embedding 端点返回空响应");
            }
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode data = root.path("data");
            if (!data.isArray() || data.isEmpty()) {
                throw new IllegalStateException("embedding 响应缺少 data 数组: " + responseBody.substring(0, Math.min(200, responseBody.length())));
            }
            List<List<Float>> out = new ArrayList<>(Collections.nCopies(data.size(), null));
            for (JsonNode item : data) {
                int idx = item.path("index").asInt(0);
                JsonNode emb = item.path("embedding");
                List<Float> vec = new ArrayList<>(emb.size());
                for (JsonNode v : emb) {
                    vec.add((float) v.asDouble());
                }
                if (idx >= 0 && idx < out.size()) {
                    out.set(idx, vec);
                } else {
                    out.set(0, vec);
                }
            }
            for (int i = 0; i < out.size(); i++) {
                if (out.get(i) == null) {
                    throw new IllegalStateException("embedding 响应缺少 index=" + i + " 的向量");
                }
            }
            return out;
        } catch (Exception e) {
            logger.error("OpenAI 兼容 embedding 调用失败", e);
            throw new RuntimeException("生成向量嵌入失败(OpenAI兼容): " + e.getMessage(), e);
        }
    }

    /**
     * 计算两个向量的余弦相似度
     * 
     * @param vector1 向量1
     * @param vector2 向量2
     * @return 余弦相似度 [-1, 1]
     */
    public float calculateCosineSimilarity(List<Float> vector1, List<Float> vector2) {
        if (vector1.size() != vector2.size()) {
            throw new IllegalArgumentException("向量维度不匹配");
        }

        float dotProduct = 0.0f;
        float norm1 = 0.0f;
        float norm2 = 0.0f;

        for (int i = 0; i < vector1.size(); i++) {
            dotProduct += vector1.get(i) * vector2.get(i);
            norm1 += vector1.get(i) * vector1.get(i);
            norm2 += vector2.get(i) * vector2.get(i);
        }

        return dotProduct / (float) (Math.sqrt(norm1) * Math.sqrt(norm2));
    }
}
