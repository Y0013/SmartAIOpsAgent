# SmartAIOpsAgent 部署文档

> 版本：v1.0.0 ｜ 适用对象：课题组内部部署运维人员
> 本文档基于项目当前配置（`pom.xml` / `application.yml` / `vector-database.yml` / `Makefile`）整理，覆盖本地开发部署与服务器生产部署两种方式。

---

## 目录

- [1. 项目概述](#1-项目概述)
- [2. 环境依赖](#2-环境依赖)
- [3. 部署架构](#3-部署架构)
- [4. 部署前准备：密钥与外部服务](#4-部署前准备密钥与外部服务)
- [5. 本地开发部署（Windows / macOS / Linux）](#5-本地开发部署windows--macos--linux)
- [6. 服务器生产部署（Linux + systemd）](#6-服务器生产部署linux--systemd)
- [7. 向量数据库部署（自建 Milvus / Zilliz Cloud）](#7-向量数据库部署自建-milvus--zilliz-cloud)
- [8. 配置项详解（application-local.yml）](#8-配置项详解application-localyml)
- [9. 部署验证清单](#9-部署验证清单)
- [10. 运维与维护](#10-运维与维护)
- [11. 常见问题排查](#11-常见问题排查)

---

## 1. 项目概述

SmartAIOpsAgent 是一个基于 **Spring Boot 3.2 + Spring AI Alibaba** 的智能运维 Agent 应用，提供：

- **RAG 智能问答**：Milvus 向量检索 + DashScope Embedding/Rerank，支持多轮对话与 SSE 流式输出
- **AIOps 智能运维**：Planner → Executor → Replanner 多 Agent 协作，自动生成《告警分析报告》
- **服务器监控**：阿里云云监控（CloudMonitor CMS）即时指标查询 + 飞书告警推送
- **扩展工具**：天气（Open-Meteo）、地图路线（高德 MCP）、文献聚合（arXiv + GitHub）

应用为 **单体 Spring Boot 服务**（端口 `9900`），内嵌静态 Web 界面，对外只依赖向量数据库与若干云端 API。

---

## 2. 环境依赖

### 2.1 基础运行环境

| 依赖 | 版本要求 | 说明 |
|------|----------|------|
| JDK | **17**（必须） | `maven.compiler.source/target = 17` |
| Maven | 3.6+ | 构建与依赖管理 |
| Docker + Docker Compose | 任意近期版本 | 仅自建 Milvus 时需要 |
| Git | 任意 | 拉取代码 |

验证：

```bash
java -version    # 应显示 17.x.x
mvn -version
docker --version && docker compose version
```

### 2.2 端口占用

| 端口 | 服务 | 说明 |
|------|------|------|
| **9900** | SmartAIOpsAgent 应用 | Web 界面 + REST API |
| 19530 | Milvus（自建） | gRPC 写入/建集合 |
| 9091 | Milvus 健康检查 | `/healthz` |
| 9000 / 9001 | MinIO | Milvus 依赖的对象存储 / 控制台 |
| 8000 | Attu Web UI | Milvus 可视化管理（可选） |

### 2.3 外部云服务（按功能可选）

| 服务 | 用途 | 必要性 |
|------|------|--------|
| 对话模型中转站（`chunxiao.ai`，OpenAI 兼容协议） | 主对话模型 `claude-sonnet-5-5` | **必填** |
| 阿里云 DashScope（百炼） | Embedding `text-embedding-v4`（当前生效）、多模态 `qwen3-vl-plus` | **必填** |
| 硅基流动 SiliconFlow | Rerank `BAAI/bge-reranker-v2-m3`（**当前生效**，免费）、Embedding `BAAI/bge-m3`（备用通道） | **必填** |
| 向量数据库（自建 Milvus 或 Zilliz Cloud） | RAG 向量存储 | **必填（二选一）** |
| 阿里云云监控 CMS（RAM 只读 AccessKey） | 服务器 CPU/内存/磁盘监控 | 可选 |
| 飞书自定义机器人 Webhook | 告警推送 | 可选 |
| 百炼 MCP 广场高德地图（Streamable HTTP） | 路线/POI 查询 | 可选 |
| 腾讯云 CLS MCP | 日志查询 | 可选 |
| GitHub Token | 提高文献聚合 API 限额 | 可选 |

> Open-Meteo 天气与 arXiv 文献聚合**无需任何 Key**。

---

## 3. 部署架构

```
┌────────────────────────────────────────────────────────────┐
│                    部署主机（Windows / Linux）               │
│                                                            │
│   ┌──────────────────────────┐   ┌──────────────────────┐  │
│   │  SmartAIOpsAgent :9900    │   │ Docker Compose        │  │
│   │  (Spring Boot 单体应用)   │──▶│ - milvus-standalone   │  │
│   │  内嵌 Web 静态页面        │   │ - etcd / minio        │  │
│   └──────────┬───────────────┘   │ - attu (Web UI :8000) │  │
│              │                    └──────────────────────┘  │
│   本地数据目录（相对项目根）：                                │
│   ./data/chat-memory     会话 JSON 持久化                   │
│   ./data/rag-session-store 会话级上传向量副本               │
│   ./data/alert-state     飞书告警冷却状态                   │
│   ./uploads              上传文件原始副本                   │
│   ./aiops-docs           组内知识库（启动时自动索引）        │
└──────────────┬─────────────────────────────────────────────┘
               │ 外网调用
   ┌───────────┼──────────────────────────────┐
   ▼           ▼                              ▼
chunxiao.ai  DashScope（Embedding/Rerank/VL） 阿里云云监控 / 飞书 / 高德MCP / arXiv
```

---

## 4. 部署前准备：密钥与外部服务

### 4.1 必须获取的密钥

1. **对话模型中转站 Key**（`CHAT_RELAY_API_KEY`）：OpenAI 兼容协议，主对话模型 `claude-sonnet-5-5`。
2. **阿里云 DashScope API Key**（`DASHSCOPE_API_KEY`）：在 [阿里云百炼控制台](https://bailian.console.aliyun.com/) 开通后获取，用于 **Embedding**（`text-embedding-v4`，当前生效）与多模态模型（`qwen3-vl-plus`）。
3. **硅基流动 SiliconFlow API Key**：在 [cloud.siliconflow.cn](https://cloud.siliconflow.cn) 注册获取，用于 **Rerank**（`BAAI/bge-reranker-v2-m3`，当前生效，免费）与 **Embedding 备用通道**（`BAAI/bge-m3`，同为 1024 维，DashScope 额度耗尽后切换）。

### 4.2 可选服务申请

- **阿里云云监控**：创建 **RAM 只读子账号**，授权 `AliyunCloudMonitorReadOnlyAccess`，记录 AccessKey ID / Secret、ECS 实例 ID（形如 `i-xxxxxxxxx`）与地域（如 `cn-beijing`）。ECS 需安装云监控插件（内存指标依赖）。
- **飞书机器人**：目标群 → 设置 → 群机器人 → 添加「自定义机器人」→ 复制 Webhook 地址（若开启签名校验，同时记录密钥）。
- **高德 MCP**：在百炼 MCP 广场订阅 `amap-maps`，获得 Streamable HTTP endpoint。

---

## 5. 本地开发部署（Windows / macOS / Linux）

### 5.1 拉取代码与配置密钥

```bash
git clone <repo-url> SmartAIOpsAgent
cd SmartAIOpsAgent

# 复制本地配置模板（该文件已 gitignore，不会被提交）
cp application-local.yml.example application-local.yml
```

编辑 `application-local.yml`，至少填入两个必填 Key（完整模板见 [§8](#8-配置项详解application-localyml)）：

```yaml
spring:
  ai:
    dashscope:
      api-key: "sk-你的DashScope密钥"
    openai:
      api-key: "你的中转站密钥"      # 也可用环境变量 CHAT_RELAY_API_KEY

dashscope:
  api:
    key: "sk-你的DashScope密钥"

# Rerank 走硅基流动（免费），不配则退回 DashScope qwen3-rerank（免费额度已耗尽会报错）
rag:
  rerank:
    api-key: "sk-你的硅基流动密钥"
```

### 5.2 启动向量数据库（自建 Milvus）

```bash
docker compose -f vector-database.yml up -d
docker ps --filter "name=milvus"   # 应看到 milvus-standalone / etcd / minio / attu
```

> 若使用 Zilliz Cloud 托管（无需 Docker），跳过本步，在 `application-local.yml` 中配置 `milvus.uri` 与 `milvus.token`（优先于 `host:port`），详见 [§7](#7-向量数据库部署自建-milvus--zilliz-cloud)。

### 5.3 编译并启动应用

```bash
mvn clean install
mvn spring-boot:run
```

首次启动会自动索引 `./aiops-docs` 下的知识库文档（`knowledge.bootstrap-index-on-startup: true`），耗时取决于文档数量。

### 5.4 一键部署（Linux / macOS）

项目自带 Makefile，一条命令完成「启动 Milvus → 启动服务 → 上传知识库」：

```bash
make init        # 完整初始化（含上传 aiops-docs 到向量库）
make check       # 健康检查
make stop && make down   # 停止应用与容器
```

### 5.5 访问验证

| 检查项 | 命令 / 地址 | 期望 |
|--------|-------------|------|
| Web 界面 | http://localhost:9900 | 打开聊天主页 |
| Milvus 健康 | `curl http://localhost:9900/milvus/health` | 返回健康状态 |
| 服务器监控 | `curl http://localhost:9900/api/server-monitor/snapshot` | 返回指标 JSON |
| Attu 管理台 | http://localhost:8000 | Milvus 可视化（自建时） |

---

## 6. 服务器生产部署（Linux + systemd）

### 6.1 打包

```bash
mvn clean package -DskipTests
# 产物：target/SmartAIOpsAgent-1.0-SNAPSHOT.jar
```

### 6.2 目录规划（示例）

```
/opt/smartaiops/
├── SmartAIOpsAgent-1.0-SNAPSHOT.jar
├── application.yml              # 从 src/main/resources 复制，按需修改
├── application-local.yml        # 密钥配置（权限 600）
├── aiops-docs/                  # 知识库目录
├── data/                        # 运行期数据（会话/告警状态，自动创建）
└── uploads/                     # 上传文件（自动创建）
```

> ⚠️ 应用以**工作目录相对路径**读取 `./application-local.yml`、`./aiops-docs`、`./data`，因此 `WorkingDirectory` 必须指向 `/opt/smartaiops`。

### 6.3 启动与开机自启（systemd）

```bash
java -jar /opt/smartaiops/SmartAIOpsAgent-1.0-SNAPSHOT.jar
```

`/etc/systemd/system/smartaiops.service`：

```ini
[Unit]
Description=SmartAIOpsAgent
After=network.target docker.service

[Service]
Type=simple
User=aiops
WorkingDirectory=/opt/smartaiops
Environment=DASHSCOPE_API_KEY=sk-xxx
Environment=CHAT_RELAY_API_KEY=xxx
ExecStart=/usr/bin/java -Xms1g -Xmx2g -jar SmartAIOpsAgent-1.0-SNAPSHOT.jar
Restart=on-failure
RestartSec=10

[Install]
WantedBy=multi-user.target
```

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now smartaiops
journalctl -u smartaiops -f     # 查看日志
```

### 6.4 反向代理（可选，Nginx）

对外提供 Web/SSE 服务时，注意 **SSE 流式接口必须关闭代理缓冲**：

```nginx
location / {
    proxy_pass http://127.0.0.1:9900;
    proxy_http_version 1.1;
    proxy_set_header Connection "";
    proxy_buffering off;            # SSE (/api/chat_stream, /api/ai_ops) 必需
    proxy_read_timeout 300s;
    client_max_body_size 55m;       # 与 multipart 上限一致
}
```

---

## 7. 向量数据库部署（自建 Milvus / Zilliz Cloud）

### 方案 A：Docker Compose 自建 Milvus（默认）

项目根目录 `vector-database.yml` 一键拉起完整栈：

```bash
docker compose -f vector-database.yml up -d
```

包含组件：

| 容器 | 镜像 | 说明 |
|------|------|------|
| milvus-standalone | `milvusdb/milvus:v2.5.10` | 向量数据库（:19530 / :9091） |
| milvus-etcd | `quay.io/coreos/etcd:v3.5.18` | 元数据存储 |
| milvus-minio | `minio/minio:RELEASE.2023-03-20` | 对象存储（控制台 :9001，admin/minioadmin） |
| milvus-attu | `zilliz/attu:v2.5` | 可视化管理台（:8000） |

数据持久化在 `./volumes/{etcd,minio,milvus}`。**清空 volumes 会导致全部向量丢失**，需重启应用触发重建索引（`knowledge.bootstrap-index-on-startup: true`），会话上传的文件需重新上传。

应用侧配置（`application.yml` 默认值，无需改动）：

```yaml
milvus:
  host: localhost
  port: 19530
  timeout: 30000
```

### 方案 B：Zilliz Cloud 托管（免运维）

1. 在 [cloud.zilliz.com](https://cloud.zilliz.com) 创建 Serverless 集群，获取 URI 与 API Token。
2. 在 `application-local.yml` 中配置（**优先于 host:port**）：

```yaml
milvus:
  uri: "https://your-cluster-id.serverless.ali-cn-hangzhou.zilliz.com.cn"
  token: "your-zilliz-api-token"
```

> 注意：Zilliz 免费版空闲后会睡眠，冷启动唤醒可能超过 10 秒，配置中 `timeout: 30000` 即为此预留，请勿调小。

---

## 8. 配置项详解（application-local.yml）

完整示例（对应 `application-local.yml.example` + 当前 `application.yml` 中引用到的占位项）：

```yaml
# ===== 必填 =====
spring:
  ai:
    dashscope:
      api-key: "sk-xxxx"                    # DashScope：Embedding / Rerank / VL 模型
    openai:
      api-key: "sk-xxxx"                    # 对话中转站（chunxiao.ai，模型 claude-sonnet-5-5）
    mcp:
      client:
        streamable-http:
          connections:
            amap-maps:                      # 可选：高德地图 MCP
              endpoint: "https://你的百炼MCP-Endpoint"
        sse:
          connections:
            tencent-cls:                    # 可选：腾讯云日志 MCP
              sse-endpoint: /sse/your-tencent-cls-endpoint

dashscope:
  api:
    key: "sk-xxxx"                          # 与上方 dashscope.api-key 一致

# ===== Rerank：硅基流动（当前生效，免费） =====
# 未配置时默认走 DashScope qwen3-rerank（免费额度耗尽后会报错，故必须配置）
rag:
  rerank:
    api-key: "sk-xxxx"                      # 硅基流动 Key
    model: BAAI/bge-reranker-v2-m3
    compatible-url: https://api.siliconflow.cn/v1/rerank
    compatible-mode: true
    instruct: ""                            # bge-reranker 不支持 instruct 参数，必须置空

# ===== Embedding：当前 DashScope，硅基流动为备用通道 =====
# DashScope 额度耗尽后：provider 改为 openai 并重启（自动重建 aiops-docs 索引；
# 会话上传文件需重新上传。不同模型向量空间不兼容，旧向量不可复用）
embedding:
  provider: dashscope                       # dashscope | openai
  openai:
    api-key: "sk-xxxx"                      # 硅基流动 Key
    base-url: https://api.siliconflow.cn
    model: BAAI/bge-m3                      # 与 text-embedding-v4 同为 1024 维

# ===== 向量数据库（方案 B 才需要；自建 Milvus 留空即可） =====
milvus:
  uri: ""
  token: ""

# ===== 服务器监控 + 飞书告警（可选） =====
server-monitor:
  aliyun-access-key-id: "你的RAM只读账号AK"
  aliyun-access-key-secret: "你的RAM只读账号SK"
  aliyun-region: cn-beijing                 # ECS 所在地域
  aliyun-instance-id: "i-xxxxxxxxxxxxxxxxx" # ECS 实例 ID
  feishu-alert:
    enabled: true
    webhook-url: "https://open.feishu.cn/open-apis/bot/v2/hook/你的token"
    sign-secret: ""                         # 飞书开启签名校验时填写
    disk-threshold-percent: 90              # 磁盘 ≥ 90% 单次即告警
    memory-threshold-percent: 85            # 内存 ≥ 85%
    consecutive-over-samples: 2             # 内存连续 2 次超阈值才推送（防瞬时尖峰）
    check-interval-seconds: 300             # 巡检间隔（最短 60s）
    cooldown-hours: 24                      # 同一告警推送成功后冷却时长

# ===== 文献聚合（可选） =====
research-feed:
  github-token: ""                          # GitHub classic PAT，提高 API 限额
```

### 等效环境变量

| 配置项 | 环境变量 |
|--------|----------|
| `spring.ai.dashscope.api-key` / `dashscope.api.key` | `DASHSCOPE_API_KEY` |
| `spring.ai.openai.api-key` | `CHAT_RELAY_API_KEY` |
| `server-monitor.aliyun-access-key-id` | `ALIYUN_ACCESS_KEY_ID` |
| `server-monitor.aliyun-access-key-secret` | `ALIYUN_ACCESS_KEY_SECRET` |
| `server-monitor.aliyun-instance-id` | `ALIYUN_INSTANCE_ID` |
| 高德 MCP endpoint | `MCP_AMAP_SSE_ENDPOINT` |
| 腾讯云 CLS endpoint | `MCP_TENCENT_CLS_SSE_ENDPOINT` |

> 🔐 **安全红线**：`application-local.yml` 已加入 `.gitignore`。Webhook、AccessKey 等真实值**永远不要**提交到 Git 或写入公开文档；泄露后立即在对应平台重置。

### 常用可调参数（application.yml）

| 配置 | 默认值 | 说明 |
|------|--------|------|
| `server.port` | 9900 | 应用端口 |
| `server-monitor.mock-enabled` | false | `true` 时不连云监控，返回演示数据（演示环境可用） |
| `prometheus.mock-enabled` / `fallback-mock-on-error` | false / true | 告警查询失败时降级为演示告警 |
| `cls.mock-enabled` | true | `queryLogs` 返回模拟日志（未接真实 CLS 前保持 true） |
| `rag.top-k` | 3 | 检索返回片段数 |
| `app.chat.memory.max-message-pairs` | 20 | 上下文携带的最大对话轮数 |
| `knowledge.session-scoped-uploads` | true | 会话上传文件跨会话隔离 |

---

## 9. 部署验证清单

按顺序执行，全部通过即部署成功：

```bash
# 1. 应用进程与端口
curl -s http://localhost:9900/milvus/health          # Milvus 连通性

# 2. RAG 问答（验证 Embedding + Milvus + 对话模型全链路）
curl -X POST http://localhost:9900/api/chat \
  -H "Content-Type: application/json" \
  -d '{"Id":"deploy-test","Question":"小组负责人是谁？"}'

# 3. 服务器监控（已配置云监控时）
curl http://localhost:9900/api/server-monitor/snapshot

# 4. 文件上传向量化
curl -X POST http://localhost:9900/api/upload -F "file=@test.md"

# 5. AIOps 报告（SSE）
curl -N -X POST http://localhost:9900/api/ai_ops -H "Accept: text/event-stream"
```

**飞书告警验证**：日志出现 `飞书磁盘/内存告警已启用` 表示配置生效；可将 `disk-threshold-percent` 临时调低触发一次测试告警，验证后调回。

---

## 10. 运维与维护

### 10.1 日常操作

| 操作 | 命令 |
|------|------|
| 查看应用日志 | `tail -f server.log`（make 启动）/ `journalctl -u smartaiops -f`（systemd） |
| 重启应用 | `make restart` / `systemctl restart smartaiops` |
| 查看 Milvus 容器 | `make status` / `docker ps --filter "name=milvus"` |
| 重建知识库索引 | 重启应用即可（启动自动索引 `./aiops-docs`） |
| 手动补传文档 | `make upload` |

### 10.2 数据目录说明

| 目录 | 内容 | 备份建议 |
|------|------|----------|
| `./aiops-docs` | 组内知识库源文档 | **必须备份**（Git 管理） |
| `./data/chat-memory` | 会话历史 JSON | 按需备份 |
| `./data/rag-session-store` | 会话上传向量副本 | 可丢弃（重传即可） |
| `./data/alert-state` | 飞书告警冷却状态 | 可丢弃 |
| `./uploads` | 上传文件原始副本 | 按需备份 |
| `./volumes` | Milvus 数据（自建时） | 可丢弃（可由 aiops-docs 重建） |

### 10.3 会话与历史管理 API

```bash
curl http://localhost:9900/api/chat/sessions                 # 会话列表
curl http://localhost:9900/api/chat/messages/{sessionId}     # 消息历史
curl -X POST http://localhost:9900/api/chat/clear            # 清空指定会话
```

---

## 11. 常见问题排查

| 现象 | 排查方向 |
|------|----------|
| 启动时 Milvus 连接失败 | ① `docker ps` 确认 `milvus-standalone` 健康；② Zilliz 用户注意冷启动唤醒超时（`milvus.timeout` 保持 ≥30000ms） |
| 对话报错 / 无回复 | 检查 `application-local.yml` 中 `spring.ai.openai.api-key`（或 `CHAT_RELAY_API_KEY`）是否有效、中转站额度是否充足 |
| 组内文档检索不到 | ① `/milvus/health` 是否健康；② 启动日志是否完成 `aiops-docs` 索引；③ `make upload` 手动补传 |
| 服务器监控无数据 | ① RAM AccessKey 是否有云监控只读权限；② `aliyun-region` / `aliyun-instance-id` 是否正确；③ ECS 是否安装云监控插件（内存指标必需）；④ 临时 `server-monitor.mock-enabled: true` 验证链路 |
| 飞书未收到告警 | ① `feishu-alert.enabled: true` 且 webhook 正确；② 日志是否有「已启用 / 已推送」；③ 内存需**连续 2 次**超阈值、磁盘单次超阈值才推送；④ 是否在冷却期（默认 24h，`cooldown-hours` 可调） |
| 地图/路线类问题不生效 | `amap-maps` MCP endpoint 未配置；天气类不受影响（Open-Meteo 免 Key） |
| AIOps 报告无日志证据 | 当前 `cls.mock-enabled: true` 为演示数据；接真实 CLS 后配置腾讯云 MCP 并置 false |
| SSE 流式输出被截断/不流式 | 经过 Nginx 时确认 `proxy_buffering off` 已配置 |
| 上传文件在其他会话可见 | 上传时未携带 `sessionId`，或 `knowledge.session-scoped-uploads` 被关闭 |
| 切换 Embedding 模型后旧数据失效 | 不同模型向量空间不兼容，属预期行为：重启重建全局索引，会话文件需重新上传 |

---

**文档维护说明**：本文档基于 v1.0.0 配置编写。若 `application.yml` 中的模型、端口、监控方式发生变更，请同步更新 [§2](#2-环境依赖) 与 [§8](#8-配置项详解application-localyml)。
