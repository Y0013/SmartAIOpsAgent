package org.example.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.example.config.MilvusProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Milvus REST v2 检索客户端。
 * <p>
 * 背景：当前 Zilliz Cloud Serverless 集群的 gRPC search/query 存在服务端异常
 * （describe/insert/delete 正常，但 search/query 一律报 collection not found，
 * 换 SDK 版本、重建集合均无效），而 REST v2 API 检索正常。
 * 因此向量检索与标量 query 统一走 REST，写入/建集合等操作仍由 gRPC 客户端完成。
 */
@Component
public class MilvusRestClient {

    private static final Logger logger = LoggerFactory.getLogger(MilvusRestClient.class);

    @Autowired
    private MilvusProperties milvusProperties;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    /** 检索结果行（search 带 distance，query 无 distance） */
    public static class Row {
        public String id;
        public String content;
        /** metadata JSON 对象的字符串形式，无则为 null */
        public String metadataJson;
        public float distance;
    }

    /**
     * 向量检索（REST /v2/vectordb/entities/search）
     */
    public List<Row> search(String collectionName, List<Float> vector, int limit,
                            String filterExpr, List<String> outputFields) {
        JsonObject body = new JsonObject();
        body.addProperty("collectionName", collectionName);
        JsonArray data = new JsonArray();
        JsonArray vec = new JsonArray();
        for (Float f : vector) {
            vec.add(f);
        }
        data.add(vec);
        body.add("data", data);
        body.addProperty("limit", limit);
        if (filterExpr != null && !filterExpr.isBlank()) {
            body.addProperty("filter", filterExpr);
        }
        body.add("outputFields", toJsonArray(outputFields));
        JsonObject params = new JsonObject();
        params.addProperty("nprobe", 10);
        body.add("params", params);

        JsonObject resp = post("/v2/vectordb/entities/search", body);
        return parseHits(resp, true);
    }

    /**
     * 标量条件查询（REST /v2/vectordb/entities/query），用于混合召回的 like 关键词分支
     */
    public List<Row> query(String collectionName, String filterExpr, long limit,
                           List<String> outputFields) {
        JsonObject body = new JsonObject();
        body.addProperty("collectionName", collectionName);
        body.addProperty("filter", filterExpr);
        body.addProperty("limit", limit);
        body.add("outputFields", toJsonArray(outputFields));

        JsonObject resp = post("/v2/vectordb/entities/query", body);
        return parseHits(resp, false);
    }

    private JsonObject post(String path, JsonObject body) {
        String base = milvusProperties.getUri();
        if (base == null || base.isBlank()) {
            base = "http://" + milvusProperties.getHost() + ":" + milvusProperties.getPort();
        }
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        String token = milvusProperties.getToken();
        try {
            HttpRequest.Builder rb = HttpRequest.newBuilder()
                    .uri(URI.create(base + path))
                    .timeout(Duration.ofSeconds(30))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString(), java.nio.charset.StandardCharsets.UTF_8));
            if (token != null && !token.isBlank()) {
                rb.header("Authorization", "Bearer " + token);
            }
            HttpResponse<String> resp = httpClient.send(rb.build(), HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                throw new RuntimeException("Milvus REST " + path + " HTTP " + resp.statusCode()
                        + ": " + truncate(resp.body(), 300));
            }
            JsonObject json = JsonParser.parseString(resp.body()).getAsJsonObject();
            int code = json.has("code") ? json.get("code").getAsInt() : 0;
            if (code != 0) {
                String msg = json.has("message") ? json.get("message").getAsString() : "";
                throw new RuntimeException("Milvus REST " + path + " code=" + code + " message=" + msg);
            }
            return json;
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Milvus REST " + path + " 调用失败: " + e.getMessage(), e);
        }
    }

    private List<Row> parseHits(JsonObject resp, boolean withDistance) {
        List<Row> rows = new ArrayList<>();
        JsonElement dataEl = resp.get("data");
        if (dataEl == null || !dataEl.isJsonArray()) {
            return rows;
        }
        for (JsonElement el : dataEl.getAsJsonArray()) {
            if (!el.isJsonObject()) {
                continue;
            }
            JsonObject hit = el.getAsJsonObject();
            Row row = new Row();
            if (hit.has("id") && !hit.get("id").isJsonNull()) {
                row.id = hit.get("id").getAsString();
            }
            if (hit.has("content") && !hit.get("content").isJsonNull()) {
                row.content = hit.get("content").getAsString();
            }
            if (hit.has("metadata") && !hit.get("metadata").isJsonNull()) {
                JsonElement me = hit.get("metadata");
                if (me.isJsonPrimitive() && me.getAsJsonPrimitive().isString()) {
                    // REST v2 会把 JSON 字段序列化成字符串返回，需解包一层避免双重转义
                    row.metadataJson = me.getAsString();
                } else {
                    row.metadataJson = me.toString();
                }
            }
            if (withDistance && hit.has("distance") && !hit.get("distance").isJsonNull()) {
                row.distance = hit.get("distance").getAsFloat();
            }
            rows.add(row);
        }
        return rows;
    }

    private static JsonArray toJsonArray(List<String> values) {
        JsonArray arr = new JsonArray();
        if (values != null) {
            for (String v : values) {
                arr.add(v);
            }
        }
        return arr;
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }
}
