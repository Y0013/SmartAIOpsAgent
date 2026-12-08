# SmartAIOpsAgent

> 智能安全告警课题组智能助手：基于 Spring Boot + AI Agent 的 RAG 问答、组内知识库与服务器运维辅助。

## 📖 项目简介

SmartAIOpsAgent 是一个面向课题组场景，在 RAG 与多种实用工具调用基础上支持组内文档与组内服务器运维监控和处理的Agent智能体，主要能力包括：

### 1. RAG 智能问答
集成 Milvus 向量数据库和阿里云 DashScope，提供基于检索增强生成的智能问答能力，支持多轮对话和流式输出。

### 2. AIOps 智能运维
基于 AI Agent 的自动化运维系统，采用 **Planner → Executor → Replanner** 多 Agent 协作，实现告警分析、日志查询、智能诊断和《告警分析报告》生成。

### 3. 扩展能力（对话内自然语言触发）
除知识库问答外，主对话 Agent 还可按需调用：**组内服务器实时指标**、**阿里云云监控告警**、**天气（Open-Meteo）**、**路线/POI（高德 MCP）**、**阿里云日志服务（CLS MCP）** 等工具；Web 侧栏另提供 **服务器监控面板**、**飞书服务器监控告警** 与 **文献聚合**。

界面与典型用法见 **[功能演示与使用截图](#-功能演示与使用截图)**（含 14 张示意图）。

## 🚀 核心特性

- ✅ **RAG 问答**: 混合检索 + Rerank + 多轮对话 + SSE 流式输出
- ✅ **组内知识库**: `aiops-docs`（成员、成果、项目、运维处置）+ 会话内上传隔离
- ✅ **服务器监控**: 阿里云云监控即时快照（CPU/内存/负载/磁盘/网络）
- ✅ **飞书告警推送**: 磁盘/内存超阈值时自动推送到飞书群/手机（默认 **24 小时**冷却，可调；Webhook 配在本地配置）
- ✅ **AIOps 运维**: 多 Agent 协作 + 告警/日志/文档联动 + 自动报告
- ✅ **天气查询**: Open-Meteo（免 Key，工具 `getCityWeatherForecast`）
- ✅ **地图与路线**: 百炼 MCP 广场高德地图（Streamable HTTP；驾车/步行/POI/周边等）
- ✅ **文献聚合**: 最近一周 arXiv + GitHub 相关条目
- ✅ **会话管理**: JSON 持久化、历史列表、可选滚动摘要
- ✅ **Web 界面**: Vue 风格静态页 + RESTful API

## 📸 功能演示与使用截图

启动后访问 **http://localhost:9900**。截图位于仓库 [`docs/images/`](docs/images/)，GitHub 上可直接预览。

| # | 功能 | 截图文件 |
|---|------|----------|
| 1 | 主界面展示 | [01-main-ui.png](docs/images/01-main-ui.png) |
| 2 | 高德地图路线规划（MCP） | [02-amap-route-mcp.png](docs/images/02-amap-route-mcp.png) |
| 3 | 日常对话 | [03-daily-chat.png](docs/images/03-daily-chat.png) |
| 4 | 服务器运维一键监控 | [04-server-monitor.png](docs/images/04-server-monitor.png) |
| 5 | 自然语言询问服务器情况与解决方案 | [05-server-nl-query.png](docs/images/05-server-nl-query.png) |
| 6 | 新鲜论文与项目一键推送 | [06-research-feed.png](docs/images/06-research-feed.png) |
| 7 | 上传文件（跨对话隔离）与多格式解析 | [07-upload-session-rag.png](docs/images/07-upload-session-rag.png) |
| 8 | 多模态识别 | [08-multimodal.png](docs/images/08-multimodal.png) |
| 9 | RAG 全局检索 | [09-rag-global.png](docs/images/09-rag-global.png) |
| 10 | 飞书告警：添加自定义机器人 | [10-feishu-add-custom-bot.png](docs/images/10-feishu-add-custom-bot.png) |
| 11 | 飞书告警：填写机器人信息 | [11-feishu-bot-profile.png](docs/images/11-feishu-bot-profile.png) |
| 12 | 飞书告警：获取 Webhook 地址 | [12-feishu-webhook-url.png](docs/images/12-feishu-webhook-url.png) |
| 13 | 飞书告警：群内消息展示 | [13-feishu-alert-in-group.png](docs/images/13-feishu-alert-in-group.png) |
| 14 | 飞书告警：手机锁屏通知 | [14-feishu-mobile-notification.png](docs/images/14-feishu-mobile-notification.png) |

---

### 1. 主界面展示

左侧：**新建对话**、**服务器监控**、**文献聚合**、近期对话列表；顶部：**服务器监控**、**AI Ops**；中部为欢迎语与输入框（支持附图、上传文件、流式/快速模式）。

![主界面](docs/images/01-main-ui.png)

**使用**：`mvn spring-boot:run` 后浏览器打开 `http://localhost:9900` 即可。

---

### 2. 高德地图路线规划（MCP）

通过百炼 MCP 广场 **高德地图**（`amap-maps`，Streamable HTTP）查询坐标与地铁路线。需在 `application-local.yml` 配置 `spring.ai.mcp.client.streamable-http.connections.amap-maps.endpoint`。

![高德路线规划](docs/images/02-amap-route-mcp.png)

**示例提问**：「从河南科技大学西苑校区到之洛阳龙门高铁站怎么走？」「附近有什么餐厅？」

**前置**：MCP 连接正常；未配置时对话仍可用，但路线类问题可能无法调工具。

---

### 3. 日常对话

支持多轮上下文、流式输出、工具自动调用（时间、天气、检索、监控等）。可结合组内知识、联网检索能力回答研究类问题。

![日常对话](docs/images/03-daily-chat.png)

**使用**：在输入框直接提问；侧栏可切换历史会话。请求体字段 **`Id`** 为会话 ID，与上传时的 `sessionId` 保持一致。

**API**：`POST /api/chat`（一次性）或 `POST /api/chat_stream`（SSE 推荐）。

---

### 4. 服务器运维一键监控

侧栏或顶栏点击 **「服务器监控」**，弹层展示阿里云云监控即时指标（CPU、内存、负载、磁盘、网络），默认每 10 秒刷新。

![服务器监控面板](docs/images/04-server-monitor.png)

**前置**：

1. 被监控的阿里云 ECS 已安装**云监控插件**（内存、磁盘等指标依赖插件上报）；
2. 创建具备云监控只读权限的 **RAM 子账号**（授权 `AliyunCloudMonitorReadOnlyAccess`），在 `application-local.yml` 配置：

```yaml
server-monitor:
  aliyun-access-key-id: "你的RAM只读账号AK"
  aliyun-access-key-secret: "你的RAM只读账号SK"
  aliyun-region: cn-beijing            # ECS 所在地域
  aliyun-instance-id: "i-xxxxxxxxxxxxxxxxx"
```

3. `server-monitor.mock-enabled: false`（`true` 时返回演示数据，可用于无云环境演示）。

**接口**：`GET /api/server-monitor/snapshot`

---

### 5. 自然语言询问服务器情况与解决方案

在对话中询问「服务器现在怎么样」「磁盘快满了怎么办」，Agent 调用 **`getLabServerRuntimeSnapshot`** 并结合 `aiops-docs` 处置文档给出结论与命令建议。

![自然语言服务器诊断](docs/images/05-server-nl-query.png)

**示例提问**：「我们服务器现在情况如何，有什么要处理的？」

**说明**：数值以阿里云云监控快照为准；清理步骤以 `disk_high_usage.md` 等文档为准。需与 [§4](#4-服务器运维一键监控) 相同的前置（云监控凭据 + ECS 插件）。

---

### 6. 新鲜论文与项目一键推送

侧栏 **「文献聚合」**：聚合最近 7 天 arXiv + GitHub 相关论文与仓库，随机展示 10 条，支持 **「再来 10 篇」**。

![文献推送](docs/images/06-research-feed.png)

**操作**：点击「获取最近自动驾驶领域文章」→ `POST /api/research-feed/start`；「再来 10 篇」→ `POST /api/research-feed/more`（携带返回的 `sessionId`，30 分钟内有效）。

**可选配置**：`research-feed.github-token` 提高 GitHub API 限额。

---

### 7. 上传文件（跨对话隔离记忆）与多格式解析

输入框旁 **上传文件**（`txt / md / doc / docx / pdf`）。带当前会话 `sessionId` 时，材料**仅本会话**可检索；**新建对话**后需重新上传。

![上传与会话隔离](docs/images/07-upload-session-rag.png)

**流程**：上传成功提示 → 在同一对话中提问「请分析这份简历」→ Agent 通过 `queryInternalDocs` 检索本会话向量片段后作答。

```bash
curl -X POST http://localhost:9900/api/upload \
  -F "file=@文档.pdf" \
  -F "sessionId=你的会话Id"
```

全局组内文档（`aiops-docs/`）仍为**所有会话**可见，见 [§9](#9-rag-全局检索)。

---

### 8. 多模态识别

点击输入框左侧 **图片** 按钮，可附图提问（模型需支持视觉，默认 `qwen3-vl-plus`）。识图结果写入当前轮对话，历史里显示为「附图×N」。

![多模态识图](docs/images/08-multimodal.png)

**示例**：上传照片后输入「分析一下这张图」。

**说明**：图片随当次请求发送；持久化会话中不保存 Base64，仅保留文字摘要。

---

### 9. RAG 全局检索

检索 `aiops-docs`（含 `group/members.md`、`achievements.md`、`projects.md` 等）及运维文档，回答指导老师、成员、成果、项目、处置方案等**组内公开知识**。

![RAG 全局检索](docs/images/09-rag-global.png)

**示例提问**：「小组负责人是谁？」「小组最近有哪些技术成果？」

**知识入库**：启动时 `knowledge.bootstrap-index-on-startup` 索引 `./aiops-docs`；亦可 `make upload` 或 `POST /api/upload`（无 sessionId 时写入全局库）。

**与会话上传区别**：全局 RAG 不限会话；会话上传见 [§7](#7-上传文件跨对话隔离记忆与多格式解析)。

---

### 10. 飞书服务器监控告警推送

应用在后台定时拉取云监控指标（与 [§4 服务器监控面板](#4-服务器运维一键监控) 同源），通过飞书自定义机器人 Webhook 向群推送告警；**同一告警类型成功推送后，冷却期内不重复发送**（默认 24 小时，`cooldown-hours` 可调）。无需单独安装 Alertmanager。

**告警触发条件（默认）**

| 类型 | 条件 | 说明 |
|------|------|------|
| 磁盘 | 根分区使用率 **≥ 90%** | 对应 `diskRootPercent`，单次巡检超阈值即推送 |
| 内存 | 内存使用率 **≥ 85%**，且**连续 2 次**巡检超阈值 | 对应 `memoryPercent`；连击判定过滤 GC/突发流量等瞬时尖峰 |

> 监控链路断开类告警为规划项，当前版本未实现。处置步骤仍可结合 `disk_high_usage.md`、`memory_high_usage.md` 等运维文档；对话内也可用 `getLabServerRuntimeSnapshot` 查看即时数值。

#### 步骤 1：在飞书群中添加「自定义机器人」

打开目标飞书群 → **设置** → **群机器人** → **添加机器人**，选择 **「自定义机器人」**（通过 Webhook 接收外部服务消息）。

![飞书：选择自定义机器人](docs/images/10-feishu-add-custom-bot.png)

#### 步骤 2：填写机器人名称与描述

建议命名便于识别，例如「课题组服务器报警 Robot」，描述中说明用途（监控组内服务器异常并推送到本群）。

![飞书：配置机器人信息](docs/images/11-feishu-bot-profile.png)

#### 步骤 3：复制 Webhook 地址并妥善保管

创建完成后页面会展示 **Webhook 地址**，点击 **复制**。请勿将完整地址提交到 GitHub 或公开博客；若泄露请在飞书侧重置机器人。

- **安全设置**（可选）：自定义关键词、IP 白名单、签名校验；启用签名校验时，将密钥填入 `application-local.yml` 的 `sign-secret`。
- 点击 **完成** 结束飞书侧配置。

![飞书：Webhook 地址](docs/images/12-feishu-webhook-url.png)

#### 步骤 4：在 SmartAIOpsAgent 中启用告警

1. 将 Webhook 写入项目根目录 **`application-local.yml`**（已 gitignore，见 `application-local.yml.example`）：

```yaml
server-monitor:
  feishu-alert:
    enabled: true
    webhook-url: "https://open.feishu.cn/open-apis/bot/v2/hook/你的token"
    sign-secret: ""                    # 若飞书启用了签名校验则填写
    disk-threshold-percent: 90         # 根分区磁盘 ≥ 该值（%）时告警
    memory-threshold-percent: 85       # 内存使用率 ≥ 该值（%）时告警
    consecutive-over-samples: 2        # 内存连续 N 次巡检超阈值才推送，防瞬时尖峰误报
    check-interval-seconds: 300        # 巡检间隔（秒）
    cooldown-hours: 24                 # 同一告警键推送成功后 N 小时内不再重复推送
```

2. 保证与 [§4](#4-服务器运维一键监控) 相同：**云监控凭据已配置**、`server-monitor.mock-enabled: false`。
3. 启动或重启应用：`make init` 或 `mvn spring-boot:run`。日志中出现 `飞书磁盘/内存告警已启用` 表示配置生效；应用就绪后会 **立即巡检一次**，之后按间隔周期巡检。

#### 步骤 5：群内告警与手机通知

当满足上表任一条件且不在冷却期内（默认 **24 小时**，`cooldown-hours` 可调）时，机器人会在群内发送结构化告警（主机、指标数值、查询时间、处置文档提示等）。成员在手机上可收到飞书 **锁屏/通知栏** 提醒（需开启飞书通知权限）。

![飞书群内告警消息](docs/images/13-feishu-alert-in-group.png)

![手机锁屏通知](docs/images/14-feishu-mobile-notification.png)

**告警文案示例**：

| 场景 | 标题示例 |
|------|----------|
| 磁盘 | `【服务器告警】根分区磁盘使用率过高` |
| 内存 | `【服务器告警】内存使用率过高` |
| 监控断开 | `【服务器告警】阿里云云监控不可达`（规划项，当前版本未实现） |

正文均含：主机 IP、当前指标、阈值、查询时间、相关运维文档提示，以及 **冷却期内不重复推送**（默认 24 小时）说明。

**与面板/对话的关系**：

| 能力 | 说明 |
|------|------|
| Web「服务器监控」弹层 | 人工查看实时指标 |
| 对话 `getLabServerRuntimeSnapshot` | 自然语言问「服务器怎么样」 |
| **飞书告警** | 磁盘/内存超阈值或监控不可达时 **主动推送**，无需打开网页 |

---

## 📚 功能使用指南（配置与 API 细则）

以下功能均可在 **Web 聊天框**（`http://localhost:9900`）用自然语言提问；Agent 会自动选择工具。请求体中的会话字段为 **`Id`**（与 `sessionId` / `id` 兼容），上传文件时建议传相同 `sessionId` 以保持「本会话私有文档」隔离。界面操作见上文 [功能演示与使用截图](#-功能演示与使用截图)。

### 组内知识库（成员 / 成果 / 项目 / 运维文档）

**知识来源**

| 来源 | 说明 |
|------|------|
| `aiops-docs/` | 启动时自动索引（`knowledge.indexed-directories`），全会话可见 |
| `aiops-docs/group/` | 成员表 `members.md`、成果 `achievements.md`、项目 `projects.md` 等 |
| 会话上传 | `POST /api/upload` 且带 `sessionId` 时，仅当前会话可检索（`knowledge.session-scoped-uploads`） |

**示例提问**

- 「小组负责人是谁？负责哪个模块？」
- 「小组最近有哪些技术成果？」
- 「SmartAIOpsAgent 项目是谁开发的？」
- 「磁盘快满了怎么办？」（会检索 `disk_high_usage.md` 等处置文档）

**上传本会话材料**

```bash
curl -X POST http://localhost:9900/api/upload \
  -F "file=@你的笔记.md" \
  -F "sessionId=session-123"
```

支持格式：`txt, md, markdown, doc, docx, pdf`（见 `file.upload.allowed-extensions`）。

---

### 查询组内服务器状况

有三种互补方式：**可视化监控面板**、**对话 + Agent 工具**、**飞书自动告警**。

#### 方式一：Web「服务器监控」面板（推荐快速查看）

1. 在 `application-local.yml` 配置云监控凭据（RAM 只读账号 + ECS 实例 ID），并确保 ECS 已安装云监控插件（见下方 [服务器监控配置](#服务器监控配置)）。
2. 打开 `http://localhost:9900`，点击侧栏或顶栏 **「服务器监控」**。
3. 面板调用 `GET /api/server-monitor/snapshot`，展示 CPU、内存、1 分钟负载、根分区磁盘、网络收发等，并按 `refresh-seconds` 自动刷新。

```bash
curl http://localhost:9900/api/server-monitor/snapshot
```

#### 方式二：在对话中询问「现在服务器怎么样」

Agent 会调用 **`getLabServerRuntimeSnapshot`**（与上述接口同源），并结合 `aiops-docs` 中的处置文档回答，例如：

- 「课题组服务器现在内存占用多少？」
- 「实验室共用机 CPU 高不高？」
- 「根分区快满了怎么处理？」

**与告警列表的区别**

| 工具 / 接口 | 含义 |
|-------------|------|
| `getLabServerRuntimeSnapshot` / `/api/server-monitor/snapshot` | **当前** 主机资源快照（CPU%、内存%、负载、磁盘% 等） |
| `queryPrometheusAlerts` | 由云监控快照按阈值推导的**活跃告警**列表（历史工具名，已不接 Prometheus） |

二者不可混用：问「内存占用多少」应看快照；问「有哪些活跃告警」应查告警工具。

相关说明文档：`aiops-docs/lab_server_snapshot_and_actions.md`。

#### 方式三：飞书监控告警（主动推送）

磁盘 **≥90%**（单次超阈值）、内存 **≥85%**（**连续 2 次**巡检超阈值）时自动推送到飞书群/手机；同类型告警默认 **24 小时**冷却（`cooldown-hours` 可调）。配置与分步截图见 **[§10 飞书服务器监控告警推送](#10-飞书服务器监控告警推送)**。Webhook 仅写在 `application-local.yml`，勿提交仓库。

---

### AIOps 智能运维

#### 做什么

一键触发 **规划 → 执行 → 再规划** 闭环：拉取云监控告警、（可选）查询 CLS 日志、检索 `aiops-docs` 处置方案、汇总证据后输出结构化 **《告警分析报告》**（Markdown）。

#### 怎么用

**Web（推荐）**

1. 启动服务并确保 `DASHSCOPE_API_KEY` 已配置。
2. 打开 `http://localhost:9900`，点击顶部 **「AI Ops」**。
3. 等待 SSE 流式输出完整报告（无需额外请求体）。

**API**

```bash
curl -N -X POST http://localhost:9900/api/ai_ops \
  -H "Accept: text/event-stream"
```

响应为 **SSE**（`text/event-stream`），与 `/api/chat_stream` 类似。

#### 参与的工具（Planner / Executor 共用）

| 工具 | 作用 |
|------|------|
| `queryPrometheusAlerts` | 查询活跃告警 |
| `getLabServerRuntimeSnapshot` | 主机资源快照 |
| `queryInternalDocs` | 检索运维/处置文档 |
| `queryLogs` | 日志（`cls.mock-enabled=true` 时为演示数据） |
| `getCityWeatherForecast` | 天气（AIOps 流程中一般不用，但已注册） |
| `DateTimeTools` | 当前时间等 |
| 腾讯云 MCP | 真实 CLS 查询（需配置 SSE 端点） |

#### 前置条件与说明

1. **云监控**：`server-monitor` 的 RAM 凭据与实例 ID 已配置（告警由云监控快照按阈值推导）；无真实环境时可设 `prometheus.mock-enabled: true` 或依赖 `fallback-mock-on-error` 使用演示告警。
2. **向量库**：`aiops-docs` 已索引（`make init` 或启动时 `knowledge.bootstrap-index-on-startup: true`）。
3. **日志**：当前 `QueryLogsTools` 在 `cls.mock-enabled: true` 时返回模拟日志；对接真实 CLS 后改为 `false` 并配置腾讯云 MCP。
4. **诚实性**：连续多次工具失败时，报告会在结论中说明原因，不会编造指标。

架构入口：`AiOpsService` → `SupervisorAgent` 调度 `planner_agent` 与 `executor_agent`。

---

### 天气查询

使用 **Open-Meteo** 公开 API（**无需 API Key**），工具名：`getCityWeatherForecast`。

**示例提问**

- 「洛阳今天天气怎么样？」
- 「成都未来三天会下雨吗？」
- 「北京气温和风速？」（未指定城市时，系统提示默认倾向 **洛阳**）

Agent **必须先调用工具** 再回答，禁止编造具体℃、风力等数值。

---

### 旅游路线 / 地图 / POI（高德 MCP）

驾车、步行、骑行、公交路线，地点搜索、周边 POI、测距、导航等，通过 **百炼 MCP 广场（Streamable HTTP）** 接入的高德地图服务（连接名 `amap-maps`）。

**示例提问**

- 「从河南科技大学开元校区到洛阳龙门站开车多久？」
- 「洛阳附近有什么适合团建的餐厅？」
- 「步行从 A 到 B 怎么走？」

**配置（必做其一）**

1. 复制 `application-local.yml.example` → `application-local.yml`（已 gitignore）。
2. 填写 `spring.ai.mcp.client.streamable-http.connections.amap-maps.endpoint`（百炼 MCP 广场分配的地址）。
3. 或通过环境变量：`MCP_AMAP_SSE_ENDPOINT`。

未配置 MCP 时，地图类问题可能无法调用工具；天气仍可用 Open-Meteo。

地理位置未说明时，Agent 默认按 **河南省洛阳市** 理解。

---

### 自动驾驶文献（arXiv + GitHub）

侧栏 **「自动驾驶文献」** 聚合 **最近 7 天** 与自动驾驶关键词相关的 **arXiv 论文** 与 **GitHub 仓库**，合并去重后随机展示 10 条，支持「再来 10 篇」。

**Web**

1. 点击侧栏 **「自动驾驶文献」**。
2. **「获取最近自动驾驶领域文章」** → `POST /api/research-feed/start`
3. **「再来 10 篇」** → `POST /api/research-feed/more`（需携带返回的 `sessionId`，30 分钟内有效）

**API**

```bash
# 开始一批
curl -X POST http://localhost:9900/api/research-feed/start

# 再来 10 篇（将 SESSION 换为 start 返回的 sessionId）
curl -X POST http://localhost:9900/api/research-feed/more \
  -H "Content-Type: application/json" \
  -d '{"sessionId":"SESSION"}'
```

可选：在 `application-local.yml` 配置 `research-feed.github-token` 提高 GitHub API 限额。

---

### 腾讯云日志（可选）

对话中若问「查一下某服务最近一个月的日志」，Agent 可调用 **腾讯云 CLS MCP**（`tencent-cls`）。

配置 `MCP_TENCENT_CLS_SSE_ENDPOINT` 或 `application-local.yml` 中对应 `sse-endpoint`；默认查询地域倾向 **`ap-nanjing`**（洛阳就近）。未配置时相关能力不可用，AIOps 可仍使用 `queryLogs` 的 Mock 数据。

---

## 🛠️ 技术栈

| 技术 | 版本 | 说明 |
|------|------|------|
| Java | 17 | 开发语言 |
| Spring Boot | 3.2.0 | 应用框架 |
| Spring AI | - | AI Agent 框架 |
| 对话模型中转站 | - | OpenAI 兼容协议，主对话 `claude-sonnet-5-5`（`CHAT_RELAY_API_KEY`） |
| DashScope | 2.17.0 | Embedding `text-embedding-v4` / 多模态 `qwen3-vl-plus` |
| 硅基流动 SiliconFlow | - | Rerank `BAAI/bge-reranker-v2-m3`（当前生效）、Embedding 备用通道 |
| Milvus | 2.6.10 | 向量数据库（自建或 Zilliz Cloud 托管） |
| 阿里云云监控 CMS | 9.0.10 | 服务器指标采集（替代原 Prometheus 方案） |
| Open-Meteo | - | 天气（免 Key） |
| 高德 MCP | - | 路线 / POI（百炼 MCP 广场，Streamable HTTP） |

## 📦 核心模块

```
SmartAIOpsAgent/
├── src/main/java/org/example/
│   ├── controller/
│   │   ├── ChatController.java           # 对话 / AIOps SSE
│   │   ├── FileUploadController.java     # 上传向量化
│   │   ├── ServerMonitorController.java  # GET /api/server-monitor/snapshot
│   │   └── ResearchFeedController.java   # 文献聚合 API
│   ├── service/
│   │   ├── ChatService.java              # ReactAgent 主对话
│   │   ├── AiOpsService.java             # AIOps 多 Agent
│   │   ├── ServerMonitorService.java     # 云监控即时查询
│   │   └── ResearchFeedService.java      # arXiv + GitHub
│   ├── agent/tool/
│   │   ├── InternalDocsTools.java        # RAG 检索
│   │   ├── ServerMonitorTools.java       # getLabServerRuntimeSnapshot
│   │   ├── QueryMetricsTools.java        # queryPrometheusAlerts
│   │   ├── OpenMeteoWeatherTools.java    # getCityWeatherForecast
│   │   ├── QueryLogsTools.java           # queryLogs
│   │   └── DateTimeTools.java
│   └── config/
├── src/main/resources/
│   ├── static/                           # Web（聊天 / 服务器监控 / 文献 / AI Ops）
│   └── application.yml
├── aiops-docs/                           # 组内 + 运维知识库（启动索引）
├── data/
│   ├── chat-memory/                      # 会话 JSON
│   ├── rag-session-store/                # 会话级上传副本
│   └── agent-skills/                     # 可选运行时 Skills（.md）
└── application-local.yml.example         # 本地密钥与 MCP（复制后使用）
```

## 📡 核心接口

### 1. 智能问答

**流式对话（推荐）**

```bash
POST /api/chat_stream
Content-Type: application/json

{
  "Id": "session-123",
  "Question": "组内服务器现在内存占用多少？"
}
```

**普通对话**

```bash
POST /api/chat
Content-Type: application/json

{
  "Id": "session-123",
  "Question": "洛阳明天天气怎么样？"
}
```

### 2. AIOps

```bash
POST /api/ai_ops
Accept: text/event-stream
```

SSE 流式返回《告警分析报告》。

### 3. 课题组服务器监控

```bash
GET /api/server-monitor/snapshot
```

### 4. 自动驾驶文献

```bash
POST /api/research-feed/start
POST /api/research-feed/more    # Body: {"sessionId":"..."}
```

### 5. 会话管理

- `POST /api/chat/clear` — 清空指定会话历史
- `GET /api/chat/sessions` — 会话列表
- `GET /api/chat/messages/{sessionId}` — 消息历史
- `GET /api/chat/session/{sessionId}` — 会话元信息

### 6. 文件与向量库

- `POST /api/upload` — 上传并向量化（可选 `sessionId` 表单字段）
- `GET /milvus/health` — Milvus 健康检查

## ⚙️ 核心配置

### 环境变量与本地文件

```bash
# 必填：主对话模型（chunxiao.ai 中转站，OpenAI 兼容协议，模型 claude-sonnet-5-5）
export CHAT_RELAY_API_KEY=your-relay-key
# 必填：DashScope（Embedding text-embedding-v4 / 多模态 qwen3-vl-plus）
export DASHSCOPE_API_KEY=your-api-key

# 可选：MCP 端点（也可写在 application-local.yml）
export MCP_AMAP_SSE_ENDPOINT=your-bailian-mcp-endpoint
export MCP_TENCENT_CLS_SSE_ENDPOINT=/sse/your-tencent-cls-endpoint
```

复制 `application-local.yml.example` → `application-local.yml`，填写中转站 Key、DashScope Key 与 MCP endpoint（勿提交真实密钥）。Rerank 走**硅基流动**（`BAAI/bge-reranker-v2-m3`，免费），在 `application-local.yml` 配置 `rag.rerank.api-key`；Embedding 亦预留硅基流动备用通道（`BAAI/bge-m3`），详见该文件注释。

### application.yml 摘要

```yaml
server:
  port: 9900

milvus:
  host: localhost
  port: 19530
  # 或用 Zilliz Cloud 托管（优先于 host:port）：
  # uri: "https://your-cluster.zilliz.com.cn"
  # token: "your-token"

spring:
  ai:
    openai:                              # 主对话：中转站 claude-sonnet-5-5
      api-key: ${CHAT_RELAY_API_KEY:}
      base-url: https://chunxiao.ai
    dashscope:                           # Embedding / 多模态
      api-key: ${DASHSCOPE_API_KEY:}
    mcp:
      client:
        streamable-http:
          connections:
            amap-maps: { ... }           # 百炼 MCP 广场高德地图
        sse:
          connections:
            tencent-cls: { ... }

knowledge:
  indexed-directories:
    - ./aiops-docs
  session-scoped-uploads: true

rag:
  top-k: 3
  hybrid.enabled: true
  rerank.enabled: true
```

### 服务器监控配置

基于**阿里云云监控 API**（无需自建 Prometheus / node_exporter / SSH 隧道）。创建具备云监控只读权限的 RAM 子账号后配置：

```yaml
server-monitor:
  enabled: true
  mock-enabled: false          # true 时不连云监控，返回演示数据
  target-host: <ECS_PUBLIC_IP>  # 面板展示用主机名
  refresh-seconds: 10
  display-timezone: Asia/Shanghai
  # 云监控凭据（敏感项建议只写 application-local.yml，或用环境变量 ALIYUN_ACCESS_KEY_ID / ALIYUN_ACCESS_KEY_SECRET / ALIYUN_INSTANCE_ID）
  aliyun-access-key-id: ""
  aliyun-access-key-secret: ""
  aliyun-region: cn-beijing    # ECS 所在地域
  aliyun-instance-id: ""       # ECS 实例 ID，形如 i-xxxxxxxxxxxxxxxxx
  feishu-alert:
    enabled: false             # 敏感项请写在 application-local.yml 并设为 true
    webhook-url: ""
    disk-threshold-percent: 90
    memory-threshold-percent: 85
    consecutive-over-samples: 2  # 内存连续 N 次超阈值才推送
    check-interval-seconds: 300
    cooldown-hours: 24         # 同一告警键推送成功后冷却（小时）
```

飞书 Webhook 与 `enabled: true` 建议只放在 **`application-local.yml`**（参考 `application-local.yml.example`），见 [§10](#10-飞书服务器监控告警推送)。

> 说明：`prometheus.mock-enabled` / `prometheus.fallback-mock-on-error` 配置仍保留，但仅作为告警查询的**降级开关**；工具名 `queryPrometheusAlerts` 为历史命名，内部已改为「拉取云监控快照、按阈值（CPU≥80% / 内存≥85% / 磁盘≥90% / 负载≥3）推导活跃告警」，不再连接 Prometheus 服务。

**占位符说明**（请替换为你实验室实际值，勿将真实 IP 提交到公开仓库）：

| 占位符 | 含义 |
|--------|------|
| `<ECS_PUBLIC_IP>` | 被监控阿里云 ECS 的公网 IP（面板展示用） |
| `aliyun-instance-id` | ECS 实例 ID，可在阿里云控制台实例列表查看，形如 `i-xxxxxxxxxxxxxxxxx` |

### AIOps / 日志相关

```yaml
cls:
  mock-enabled: true   # false 且接入真实 CLS 后，queryLogs 才返回线上日志

research-feed:
  github-token: ""     # 可选，提高 GitHub Search 限额
```

## 🚀 快速开始

### 1. 环境准备

```bash
export CHAT_RELAY_API_KEY=your-relay-key   # 主对话模型（中转站）
export DASHSCOPE_API_KEY=your-api-key      # Embedding / 多模态
# 可选：配置 application-local.yml 中的 MCP 与硅基流动 rerank.api-key
```

### 2. 启动应用

**方法一：手动**

```bash
docker compose -f vector-database.yml up -d
mvn clean install
mvn spring-boot:run
```

**方法二：一键（Linux/macOS Makefile）**

```bash
make init   # 启动 Milvus → 启动服务 → 上传 aiops-docs 到向量库
```

### 3. 使用示例

**Web 界面**

```
http://localhost:9900
```

侧栏：**新建对话**、**服务器监控**、**自动驾驶文献**；顶部：**AI Ops**；输入框旁：**上传文件**、**图片识图**。各功能截图见 [docs/images/](docs/images/)。

**命令行**

```bash
# 健康检查
curl http://localhost:9900/milvus/health

# 上传全局文档（无 sessionId）
curl -X POST http://localhost:9900/api/upload -F "file=@document.md"

# 智能问答
curl -X POST http://localhost:9900/api/chat \
  -H "Content-Type: application/json" \
  -d '{"Id":"test","Question":"磁盘快满了怎么办？"}'

# 服务器快照
curl http://localhost:9900/api/server-monitor/snapshot
```

## 💡 常见问题

| 现象 | 处理 |
|------|------|
| 组内文档搜不到 | 确认 Milvus 已启动；`make upload` 或 `knowledge.bootstrap-index-on-startup` |
| 服务器监控无数据 | 检查 RAM 凭据 / `aliyun-region` / `aliyun-instance-id`；ECS 是否已装云监控插件；或临时 `server-monitor.mock-enabled: true` |
| 飞书未收到告警 | 确认 `application-local.yml` 中 `feishu-alert.enabled` 与 `webhook-url`；日志是否有「飞书磁盘/内存告警已启用/已推送」；磁盘是否单次超阈值、内存是否**连续**超阈值（需 ECS 已装云监控插件）；是否仍在冷却期内（默认 24 小时） |
| 天气正常、路线失败 | 配置 `amap-maps` 的 MCP endpoint（百炼 Streamable HTTP） |
| AIOps 报告无日志证据 | 当前多为 `cls.mock-enabled` 演示数据；需接入 CLS MCP |
| 上传文件其他会话也能看到 | 上传时是否传了 `sessionId`；`knowledge.session-scoped-uploads` 是否为 true |

---

**版本**: v1.0.0  
**作者**: Yu PengYuan  
**许可证**: MIT
