package org.example.tool;

import io.milvus.client.MilvusServiceClient;
import io.milvus.param.ConnectParam;
import io.milvus.param.R;
import io.milvus.param.RpcStatus;
import io.milvus.param.collection.DropCollectionParam;
import io.milvus.param.collection.HasCollectionParam;

/**
 * 删除 Milvus Collection 的工具类
 * 用于重建 Collection 时清理旧数据
 */
public class DropCollection {
    
    public static void main(String[] args) {
        MilvusServiceClient client = null;

        try {
            // 支持 Zilliz Cloud（通过环境变量）或自建 Milvus
            String uri = System.getenv("MILVUS_URI");
            String token = System.getenv("MILVUS_TOKEN");

            ConnectParam.Builder builder = ConnectParam.newBuilder();
            if (uri != null && !uri.isEmpty()) {
                System.out.println("正在连接到 Zilliz Cloud: " + uri + "...");
                builder.withUri(uri);
                if (token != null && !token.isEmpty()) {
                    builder.withToken(token);
                }
            } else {
                System.out.println("正在连接到 Milvus localhost:19530...");
                builder.withHost("localhost").withPort(19530);
            }
            client = new MilvusServiceClient(builder.build());
            System.out.println("✓ 连接成功");
            
            String collectionName = "biz";
            
            // 检查 Collection 是否存在
            R<Boolean> hasResponse = client.hasCollection(
                HasCollectionParam.newBuilder()
                    .withCollectionName(collectionName)
                    .build()
            );
            
            if (hasResponse.getData()) {
                System.out.println("发现 Collection: " + collectionName);
                System.out.println("正在删除...");
                
                // 删除 Collection
                R<RpcStatus> dropResponse = client.dropCollection(
                    DropCollectionParam.newBuilder()
                        .withCollectionName(collectionName)
                        .build()
                );
                
                if (dropResponse.getStatus() == 0) {
                    System.out.println("✓ Collection 已成功删除");
                    System.out.println("\n请重启 Spring Boot 应用，它会自动创建新的 FloatVector Collection");
                } else {
                    System.err.println("✗ 删除失败: " + dropResponse.getMessage());
                }
            } else {
                System.out.println("Collection '" + collectionName + "' 不存在");
            }
            
        } catch (Exception e) {
            System.err.println("错误: " + e.getMessage());
            e.printStackTrace();
        } finally {
            if (client != null) {
                client.close();
            }
        }
    }
}
