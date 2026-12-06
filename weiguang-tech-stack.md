# 微光 · 技术选型梳理

> 依据《「微光」AI 情感陪伴 App 产品需求文档》（首发 Android、2核4G 低成本部署、重度单人测试 ≈15 元/月 API）整理。
> 原则：**端侧优先（省 API 成本）、供应商解耦（可热切换模型）、单机可跑（MVP 不引入微服务/中间件集群）**。

---

## 1. 选型总览

| 层 | 选型 | 一句话理由 |
|---|---|---|
| 移动端 | Kotlin + Jetpack Compose + Material 3（暗色），minSdk 26 | 原生满足性能/音频链路要求；Compose 做呼吸灯、星空粒子等动效成本低 |
| 语音识别 ASR | **Vosk 端侧离线**（中文 small 模型）+ VAD 静音判停 | 零 API 成本、隐私友好（原始音频不落盘）、离线可用 |
| 语音合成 TTS | Qwen-Audio-3.1-TTS-Flash 云端**流式**（0.2 元/万字符） | 首包延迟低，按字符计费可控；配合句级流水线满足端到端 ≤1s |
| 后端框架 | **Spring Boot 4.1.0** + Java 21（虚拟线程）· Spring AI **2.1.0** | 流式/SSE/WebSocket 这类 IO 密集场景，虚拟线程以极小成本扛并发；Boot 4.1 线与 Spring AI 2.1.x 配套固定（glimmer-server 已落地） |
| 模型编排 | **Spring AI 2.1.0 + Spring AI Alibaba 2.1.0.1**（ChatModel 抽象 + graph-core 状态机）；AgentScope 暂不进 | Qwen 走 DashScope 原生 starter（含 VL/向量/流式语音），豆包走 openai-starter；路由规则配置化；AgentScope 属多智能体方案，P0 单角色不需要（§4） |
| 对话模型路由 | 闲聊/陪伴 → **豆包 Character**；复杂推理/多模态 → **Qwen3.5** | 成本分层：高频闲聊走低价角色模型，重度能力按需走 Qwen |
| 视觉理解 | Qwen3.5 多模态接口（图片/视频帧） | 与文本共用供应商，减少一家接入成本 |
| 长期记忆 | **Qwen3-VL-Embedding** 统一向量空间 + **PGVector**（HNSW） | 文本/图片同库同空间检索；PGVector 与业务库共实例，2C4G 零额外组件 |
| 持久层/ORM | **MyBatis-Plus 3.5.19**（boot4 专用 starter）+ 手写 SQL；**不用 JPA/Flyway** | 向量检索、账单聚合、关怀调度全是重手写 SQL 场景，MP+XML 顺手；schema=幂等脚本+编号升级（weiguang-db-design.md） |
| 数据存储 | PostgreSQL 16（业务 + pgvector 扩展，**独立库 `glimmer`**）+ 端侧 Room/SQLCipher | 一库两用；正文 AES-256-GCM 字段级加密，可检索性靠明文关键词数组+向量（db-design §5） |
| 部署 | Docker Compose：app + postgres + nginx，单机 2C4G 按量 | 匹配 PRD 成本约束；预留拆分能力 |

## 2. 总体架构

```mermaid
flowchart LR
  subgraph dev["端侧 Android（Kotlin / Compose）"]
    UI["暗色 UI · 呼吸灯 · 星空粒子"]
    VAD["VAD 判停/打断检测"]
    ASR["Vosk 离线识别"]
    Player["流式 TTS 播放"]
    Room["Room+SQLCipher 本地缓存 20 轮"]
  end
  subgraph cloud["云端单机 2C4G（Docker Compose）"]
    GW["Spring Boot 4 + Spring AI/SAA 网关"]
    RT["Graph 路由：意图分类→模型选择"]
    MEM["记忆服务：写入/摘要/检索"]
    PG[("PostgreSQL 16 + PGVector")]
  end
  subgraph llm["第三方模型 API"]
    DBX["豆包 Character（闲聊）"]
    QW["Qwen3.5（推理/视觉）"]
    EMB["Qwen3-VL-Embedding"]
    TTS["Qwen-Audio TTS-Flash"]
  end
  UI -- "SSE 文本流 / WebSocket 语音" --> GW
  ASR --> GW
  GW --> RT
  RT --> DBX
  RT --> QW
  GW --> MEM --> PG
  MEM --> EMB
  GW --> TTS --> Player
  Room -. "断网缓存·恢复后同步" .-> GW
```

要点：
- **三条通道**：REST（账号/配置/历史分页）、SSE（文本流式回复）、WebSocket（语音双向流：上行 PCM 识别结果、下行 TTS 音频块与控制事件）。
- **Graph 编排第一版 = spring-ai-alibaba-graph-core（对齐线 2.1.0.1 ↔ AI 2.1.x）**：`意图分类 → 路由 → 记忆检索(RAG 注入) → 生成 → 摘要/向量化落库`。节点少、无循环，不再自研状态机。若 P1+ 出现多角色群聊等 agent 协作需求，AgentScope Java 可作为图节点内部实现引入，编排/记忆/语音管道复用，不推翻。
- 意图分类本身走**规则 + 小模型/低成本模型**（关键词、消息长度、是否带图），避免"路由前先烧一次贵的调用"。

## 3. 逐层拆解

### 3.1 客户端（Android）

| 关注点 | 选型 | 说明 |
|---|---|---|
| 语言/UI | Kotlin + Jetpack Compose + Material 3 DynamicDark | 星空黑 #0D1B2A / 微光橘 #FF9F43 做成主题 token；Compose Canvas 实现呼吸灯、粒子 |
| 兼容 | minSdk 26（Android 8.0），target 最新 | 覆盖主流机型；粒子效果按机型分档（低端降帧/静态星点） |
| 音频采集 | AudioRecord 16kHz 单声道 PCM → 分块喂 Vosk | 配 silero-vad 或 WebRTC VAD 做端侧判停与打断信号 |
| 音频播放 | Media3 ExoPlayer / AudioTrack 流式 | 支持边收边播、随时 flush（打断即停） |
| 网络 | OkHttp（SSE + WebSocket）+ kotlinx.serialization | 断线重连、指数退避 |
| 本地存储 | Room + **SQLCipher**（AES-256） | 最近 20 轮对话缓存、恢复后同步（PRD 可用性要求） |
| 相机/图片 | CameraX + 压缩（长边≤1080p、质量~80、≤500KB） | 压缩直接决定视觉 API 成本 |
| 后台 | 语音通话用 Foreground Service | 避免息屏杀进程导致通话中断 |
| 工程 | Hilt（DI）+ Coroutines/Flow + DataStore | 常规现代栈，无额外中间件 |

### 3.2 语音链路（P0，端到端 ≤1s）

延迟预算（说话结束 → 听到 AI 首声）：

| 环节 | 预算 | 手段 |
|---|---|---|
| 端侧判停（尾点） | ~150–250ms | VAD 静音阈值自适应 |
| 上行 + 服务端接收 | ~50–100ms | WebSocket 帧级传输 |
| LLM 首 Token | ~300–500ms | 短 prompt、路由到快模型、系统提示词缓存 |
| TTS 首包 | ~150–300ms | **句级流水线**：LLM 每凑满一句即送 TTS，不等全文 |
| 播放启动 | ~50ms | AudioTrack 预缓冲压到 100ms 内 |

- **全双工打断（barge-in）**：播放期间麦克风不关，VAD 检测到用户开口 → 立即 flush 播放队列 + 取消服务端生成（WS 控制帧）+ 新语音流接管。
- 工程建议分两步：先交付**半双工 + 手动打断**（点击/按键），再开 VAD 自动打断——自动打断的误触（咳嗽、背景电视声）需要调参期。

### 3.3 模型编排与路由（Spring Boot + Spring AI）

- **Java 21 + Spring Boot 4.1.0**：虚拟线程承接 SSE/WS 长连接；`-Xmx1280m` 级别即可跑在 2C4G（PG 同机时）。
- **Spring AI 2.1.0 + Spring AI Alibaba 2.1.0.1**：统一 `ChatModel`/`EmbeddingModel`/音频接口抽象——Qwen 侧用 SAA 的 `spring-ai-alibaba-starter-dashscope`（对话/视觉/向量/**流式 ASR·TTS** 原生覆盖，替掉自研语音 WS 客户端），豆包侧保留 `spring-ai-starter-model-openai` 走 Ark OpenAI 兼容端点；业务层只依赖 Spring AI 核心接口，**换供应商=改配置**。
- **路由规则（配置化，支持热更）**：

| 输入特征 | 目标模型 | 理由 |
|---|---|---|
| 纯文本闲聊/情感陪伴（默认） | 豆包 Character | 人设对话专精 + 单价低（月成本可压到 <2 元） |
| 复杂推理/长上下文/工具需求 | Qwen3.5 | 能力兜底 |
| 带图片/视频帧 | Qwen3.5 多模态 | 视觉必需 |
| 记忆检索 query 向量化 | Qwen3-VL-Embedding | 与图片同空间 |

- 失败降级：主模型超时/限流 → 同能力备选供应商（供应商双活是路由层第二职责）。
- **主动关怀（主动发消息）= graph 条件边 + 有界循环，不是多 agent**：`定时扫描 → 触发判定 → 记忆召回 → 生成 → 自检(critic→改写 ≤1 轮) → 放行/静默跳过` 是**固定节点序列**，每节点单次 LLM 调用——看起来像"秘书→顾文→编辑"三人协作，实际没有动态角色协商，用不上 agent 运行时。难点反而全在系统侧，agent 框架一律帮不上：
  - **触发判定以非 LLM 为主**：静默时段、全局频控、记忆信号（未兑现约定/activeTopic/衰减分）打分，阈值以下不进生成，先省 80% 调用；
  - **用户级退避**：连续 N 次未回复 → 频次减半/冷却，回复率埋点回写任务表，数据驱动闭环；
  - **调度**：PG 任务表 + `@Scheduled` 扫描（与 §3.6 Redis 触发条件对齐，千人级零压力）；
  - **打扰型消息审核从严**：无对话上下文的主动推送门槛高于会话内，双向审核 + 价值分阈值，不达标宁可不发。

### 3.4 记忆与检索（P0）

三层记忆结构（写入异步化，不阻塞对话响应）：

| 层 | 内容 | 载体 |
|---|---|---|
| 会话内 | 最近 N 轮原文窗口 | 服务端内存 + 端侧缓存 |
| 情节记忆 | 会话摘要、关键事实（人/宠物/作息/约定） | PG 业务表 + 向量列 |
| 多模态档案 | 用户图片 + 图片 caption、高价值片段 | Qwen3-VL-Embedding 向量，PGVector HNSW 索引 |

- 检索策略：`top-k(3~5) + 时间衰减 + 相似度阈值过滤 + 去重`，命中片段以「◈ 记忆引用」形式注入 prompt（原型 UI 已体现该展示形态）。
- 图片入库先走一次视觉模型生成 caption，**caption 文本向量 + 原图向量双写**——检索召回更稳，也天然给了"多模态 API 不可用时退化为纯文本向量"的降级路径。

### 3.5 数据与安全

- PostgreSQL 16 单实例：业务表 + pgvector 扩展；对话正文 **AES-256-GCM 字段级加密**（密钥走 KMS/环境变量，不入库）。
- 语音：端侧识别，**原始音频不落盘**（PRD 承诺）；上行仅识别文本与必要特征。
- 传输 TLS；认证 JWT（access+refresh）；内容安全：输入/输出双向审核（陪伴类产品红线），夜间用户群体补充未成年人保护策略。

### 3.6 部署与运维

- Docker Compose：`app`（Spring Boot）+ `postgres`（pgvector 官方镜像）+ `nginx`（TLS/静态）；单机 2C4G 按量付费（30–50 元/月）。
- 观测：Spring Boot Actuator + 结构化日志 + 模型调用埋点（token 用量、首包延迟、路由命中）——成本与延迟 SLA 都靠它验证。
- **Redis：MVP 不上，接口留好**。现阶段各候选用途均有更便宜替身（热上下文→Caffeine/PG、异步记忆写入→进程内队列+PG outbox 表、限流→Bucket4j、登录态→JWT、WS 会话→单实例内存 Map、推送调度→@Scheduled+任务表）。触发引入条件：①后端实例≥2（跨实例 WS/pub-sub）；②DAU 上千后资料读 QPS 上升；③大规模延迟队列。工程约束：缓存统一走 Spring Cache 抽象（CacheManager），Caffeine→Redis 改配置不改代码，业务禁止依赖 Redis 特有结构。
- 扩展预留：模型层已抽象；PG 读写分离/向量库迁 Milvus、网关横向扩容都在 V1.5 之后按数据决策，MVP 不做。

## 4. 关键选型对比（为什么不是别的）

| 决策点 | ✅ 选择 | 备选 | 结论 |
|---|---|---|---|
| ASR | Vosk 端侧 | sherpa-onnx + Paraformer(FunASR)；whisper.cpp；云端 ASR | Vosk 满足零成本+离线，但中文口语准确率一般：**sherpa-onnx Paraformer 列为首选备胎**（同样端侧免费，中文更强，onnxruntime-mobile 可跑）；云端 ASR 只作兜底开关 |
| 向量库 | PGVector | Milvus / Qdrant / sqlite-vec | 2C4G 装不下 Milvus 的胃口；Qdrant 多一个运维组件；百万级以内向量 PGVector HNSW 完全够，且与业务库同实例、同备份 |
| 编排框架 | Spring AI + Spring AI Alibaba（ChatModel 抽象 + graph 状态机） | LangChain4j / LangGraph 系 / AgentScope Java / 纯自研 | 团队 Java 栈，Spring 生态自然；LangChain4j 能力重叠二选一；**AgentScope（io.agentscope 2.0.5）评估后不进**——其价值在多智能体协作，微光 P0 是单角色陪伴，且 agent 循环给 ≤1s 语音流水线添不确定性；留作 P1+ 群聊/工具 agent 的节点级实现选项 |
| 移动端 | 原生 Kotlin/Compose | Flutter / React Native / uni-app | 音频流、VAD、前台服务、OLED 暗色深度定制都是原生强项；单端首发无跨端诉求，混合栈反而增加语音链路风险 |
| 主动发消息编排 | graph 固定管线 + critic 有界循环（§3.3） | 多 agent 协商（秘书/写手/编辑各自 agent 化） | 「生成→自检」确有双角色味，但节点序固定、循环有界，graph 条件边即可表达；agent 运行时带来的自主性在"是否打扰用户"这种保守决策上是负资产（不可控、难归因、成本抖动） |
| TTS | 云端流式 Qwen-Audio | 端侧 Piper/本地模型 | 端侧中文音质与"顾文"人设音色选择少；0.2 元/万字符成本足够低；保留端侧兜底选项（弱网时降级为提示音+文字） |
| 数据库 | PostgreSQL 16 | MySQL+独立向量库 | PG 一库双用（业务+向量），少一个组件 |

## 5. 风险与对策

| # | 风险 | 影响 | 对策 |
|---|---|---|---|
| 1 | PRD 中模型名（Qwen3.5 / Qwen-Audio-3.1-TTS-Flash / Qwen3-VL-Embedding）与单价为规划值 | 接入时版本/价格变动 | 上线前以厂商控制台实际在售型号与价格复核；Spring AI 抽象层保证换型号只改配置 |
| 2 | Vosk 中文 small 模型口语/方言准确率 | 语音体验翻车 | 备选 sherpa-onnx+Paraformer；灰度期保留云端 ASR 开关；ASR 置信度低时走"请再说一遍"话术 |
| 3 | 全双工打断误触发（背景音/电视） | 频繁误打断很劝退 | 先半双工+手动打断上线；VAD 加能量+时长双阈值与回声消除（AEC）后再放开 |
| 4 | 2C4G 单机 JVM+PG 混部内存挤压 | 服务抖动 | app `-Xmx` 上限 1280m；PG `shared_buffers=512MB`；音频/图片全流式，禁止整包入内存 |
| 5 | 端到端 1s 语音延迟超预算 | SLA 不达标 | 句级流水线 + 首包埋点监控；预算拆解见 §3.2，任一环节超标先动路由（闲聊走更快的豆包） |
| 6 | 情感陪伴类合规（内容安全/未成年人/隐私） | 商店审核与舆情 | 双向内容审核、敏感场景转介提示、加密与"不落盘"承诺落到代码与审计日志 |
| 7 | 多模态 Embedding 接口不稳 | 记忆写入失败 | caption 文本向量双写降级路径（§3.4）；写入走异步队列可重试 |

## 6. 成本复核（重度单人测试，日均 20 次混合交互）

| 项 | 方案 | 月成本 |
|---|---|---|
| 文本+多模态 | Qwen3.5 全量 | ≈ 11.28 元 |
| 文本+多模态 | 动态路由闲聊→豆包 Character | **< 2 元** |
| TTS | 0.2 元/万字符 × ~12 万字 | ≈ 2.40 元 |
| ASR | 端侧 Vosk | 0 元 |
| Embedding | Qwen3-VL-Embedding | ≈ 1.16 元 |
| 服务器 | 2C4G 按量 | 30–50 元 |
| **合计** | | **API ≈15 元 + 服务器**（路由开启后 API 可压到 ≈6 元） |

持续优化手段（PRD 已列，落到实现）：系统提示词前缀缓存、图片压缩（≤500KB）、路由阈值调优、记忆写入批量异步化。

## 7. 分阶段落地清单

| 阶段 | 技术任务 |
|---|---|
| MVP（6 周） | Compose 暗色骨架 + SSE 文本流；Spring AI 单模型接入（先 Qwen 一家跑通）；Vosk 半双工语音（手动打断）；PG 单实例 + Room 缓存同步 |
| V1.0（4 周） | Qwen3.5 视觉接入 + 图片压缩管线；PGVector 三层记忆 + RAG 注入；豆包 Character 双供应商路由 + 降级；句级 TTS 流水线 + VAD 自动打断（灰度开关）；商店合规（审核/隐私政策） |
| V1.5（4 周） | 情绪感知（语调/文本特征→回复风格参数）；主动关怀：任务表调度 + 关怀 graph（触发打分→召回→生成→critic）+ 用户级退避，先厂商推送；埋点看板（成本/延迟/路由命中/**打扰-回复率**） |
| V2.0（6 周） | 多角色系统（人设模板表）；音色定制；分享片段生成（导出渲染）；付费订阅（计费走量价分离） |

## 8. 待决策（需要产品/你拍板）

1. **豆包与 Qwen 双供应商是否同时接入 MVP？** 我的建议：MVP 只接 Qwen 跑通全链路，V1.0 再上双路由——先保功能闭环，成本优化第二步做。
2. 主动关怀推送通道：厂商推送（免费、够用）vs 自建长连接（省电差）——倾向厂商推送。
3. Vosk vs sherpa-onnx：若内测语音准确率不达标，是否直接切后者（端侧方案内换，零成本，仅工程 2–3 天）。
4. 多角色（V2.0）人设是否允许 UGC：涉及审核成本与合规，建议先官方角色池。
