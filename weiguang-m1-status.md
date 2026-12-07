# 微光 M1 研发状态（服务端 + 安卓 双轨）

> 更新：2026-12-07 10:50 ｜ 本轮目标：三人格 + 三 Agent 协作架构（核心对话/记忆管家/主动触发）

## 三人格（已上线）
- **真名定版**：`知晚`(listener，默认) / `予澈`(analyst) / `雨停`(healer)；`guwen` 显示名改「微光·旧版」归档（顾文退役，V4 已打线上）。
- 名字三处一致：persona 表 name（UI/API）→ 人设 md 首行身份句（模型自我认同，实测问"你叫什么"三答全对）→ 安卓离线兜底常量。
- 服务端：`GET /api/personas`（PersonaVO 目录）、`ChatSendDTO.personaCode`、**一人格一活跃会话**（ensureConversation 按 persona 复用）、V3 迁移已打线上（含 app_user 缺列漂移修复）。
- 安卓：顶部人格 chips（暖描边选中态）+ tagline + 空态欢迎；离线兜底静态三人格。APK 已装模拟器。
- 人设 prompt 各自独立（persona/{code}.md），统一红线：**无 ◈ 记忆条目时绝不虚构"上次我们聊过"**（实测抓到 analyst 编造记忆，修复复测干净）。

## 三 Agent 协作（本轮新增）
| Agent | 载体 | 状态 |
|-------|------|------|
| ① 核心对话 | `ChatServiceImpl`：人格 prompt + 情绪上下文 + 记忆注入，单 prompt 一次成型（不拆理解/生成，省 token 保语气） | ✅（M1 已有，本轮接真记忆） |
| ② 记忆管家 | `MemoryExtractServiceImpl`：每 4 用户轮次 → `memory_outbox` 入队（热路径仅毫秒级 insert）→ @Scheduled 20s 异步消费 → qwen 结构化提炼（宁缺毋滥 JSON）→ sha256 去重 → AES 加密 + text-embedding-v3 → `memory_item`(vector 1024 + hnsw) | ✅ E2E：喂 4 轮橘猫/川菜/考试 → 落库 1 条含全部关键词 |
| ③ 主动触发 | `CareTriggerServiceImpl`：@Scheduled 60s 扫描（静默>12h、活跃 7 天内、免打扰 9-23 点、日限 2 条、**上次发了没回→冷却抑制**）→ 人格+真记忆生成一条轻关怀 → 写会话 `kind=care`，客户端下次同步可见 | ✅ E2E：sent + care 消息落库；推送通道 M4 接入 |
- 召回：`PgVectorMemoryRecallService`（@Primary 顶掉 Noop）：cosine top-K + 阈值 **0.55**（v3 实测：相关 ~0.585，无关 <0.42；原 0.72 过严）+ heat≥0.3；`ObjectProvider` 软依赖，embedding 挂掉自动降级空召回，**绝不拖垮聊天**。E2E：跨人格（listener 记的猫名，analyst 答出"摩卡"）+ `memory_ref` 事件。
- 记忆隔离模型：**memory 按 user 隔离、跨人格共享**（同一微光三个侧面共用关于用户的档案），会话短期上下文按人格隔离。
- care 防虚构加强：模型曾把人设背景（"养过绿植"）说成用户说过——prompt 已明确"人设背景≠用户信息，无记忆只聊通用近况"。
- 配置：`glimmer.memory.{every-n-turns,window-messages,min-heat}`、`glimmer.care.{enabled,idle-hours,quiet-*,max-per-day...}`（prod 默认关，dev 开）；`spring.ai.model.embedding=openai` 必须显式开（默认 none）。
- 坑：**yml 会覆盖 GlimmerProperties 的 Java 默认值**——改默认人格要记得 `application.yml` 的 `glimmer.persona.default-id` 才是最终来源。

## 结论：三条交付面都编译通过、端到端验证

| 轨道 | 构建 | 端到端验证 |
|------|------|-----------|
| 服务端 glimmer-server | `mvnw test` **17/17** BUILD SUCCESS（context 3.8s） | **SSE 全链路真流式**：登录→JWT→`/api/chat/stream`→qwen-plus，人设贴合；无效 token 走 SSE 返回 401（非 500）；done 帧带 model |
| 安卓 gw | `gradlew :app:assembleDebug` BUILD SUCCESSFUL，`app-debug.apk` 已产出 | Retrofit+Room+SSE 客户端+登录/聊天 UI；401 静默 refresh 重放；游标读取移到后台线程 |
| H5 原型 | 静态托管即可 | **直连真服务**：浏览器内登录 uid=2→`sendText` 走真实 SSE→顾文真回复（conv=4，1806ms，tok 422/36），控制台零报错 |

## 服务端本轮改动

### 依赖（pom.xml）
- `spring-boot-starter-mail`（163 SMTP 验证码）
- `jjwt` 0.13.0（api/impl/jackson）
- `spring-security-crypto`（BCrypt，不引 security 全家桶）
- `mybatis-plus-jsqlparser` 3.5.19（分页插件需要）
- `h2`（test scope，让 MP 的 SqlSessionFactory 无 PG 也能实例化）

### 配置（application.yml）
- 修正 `spring.threads.mode=virtual` → **`spring.threads.virtual.enabled=true`**（原键不存在）
- 新增 `spring.mail`（smtp.163.com:465 SSL）、`glimmer.auth`（JWT）、`glimmer.code`、`glimmer.chat`
- **关键坑**：Spring AI 2.1 起用 openai-java SDK，`base-url` 要写**含版本段全路径** `https://dashscope.aliyuncs.com/compatible-mode/v1`；且 starter 的 `chat.options.model` 不再自动合并进运行时 Prompt（默认落到 gpt-5-mini 报 404）。→ 模型/温度改由 `glimmer.chat.default-model/default-temperature` 在网关里显式注入。

### 包结构（按规范分层）
```
common/{api=R,PageResult  exception=BizException,ErrorCode,Handler  util=BeanCopyUtils,JsonUtils,UserContext}
config/{GlimmerProperties, MybatisPlusConfig(分页+审计填充), WebMvcConfig, AuthInterceptor}
entity/ AppUser,UserSetting,Persona,Conversation,Message,ModelCallLog   （JSONB 用 JacksonTypeHandler + autoResultMap）
mapper/ 六个 BaseMapper（向量自定义 SQL 留 M2 的 XML）
dto/     SendCode,Register,Login,Refresh,ChatSend
vo/      User,TokenPair,Conversation,Message
service/ + impl/  Auth,Token,Crypto,VerificationCode,Mail,Persona,Conversation,Chat,MemoryRecall(noop),Moderation(noop),ModelCallLog
infra/llm/ LlmGateway(接口)+SpringAiLlmGateway+Llm{ChatRequest,Message,Chunk,Reply}
controller/ Auth,Chat(SSE),Conversation,User
```
- Service 全部**接口+实现类**；LLM 推理**封装在网关**；浅拷贝用 `BeanCopyUtils`（`BeanUtils.copyProperties`）。

### 单测（16 个新增，无 Spring 上下文纯单元）
- `CryptoServiceTest`：AES-GCM 往返/随机 nonce/tag 篡改返回 null/空文本/5000 字长文。
- `JwtTokenServiceTest`：access 往返、access↔refresh 跨型拒绝、篡改/换密钥/过期全拒。
- `VerificationCodeServiceTest`：验证码一次性、大小写无关、60s 限频、scene 隔离。
- `BeanCopyUtilsTest`：浅拷贝 + VO 无 passwordHash 字段天然不穿透。

### 本轮行为修正
- `WebMvcConfig` 放开 CORS（`/api/**`，本机联调用，M4 收紧）——H5 file://origin 也能直连。
- `GlobalExceptionHandler` 改为**直接写 response**：SSE 端点（Accept: text/event-stream）上抛 BizException 时内容协商会炸 500，现在 401/403 语义码正常透出；`isCommitted` 后跳过（由流内 error 帧兜底）。
- done 帧 `model` 字段补真实模型名。
- **双供应商路由上线（M4 能力提前解锁）**：`SpringAiLlmGateway` 重构为 Qwen（starter bean）+ 豆包（Ark，懒建 `OpenAIClientImpl/AsyncImpl`，绕开容器多 bean 问题）。路由：`routeReason=chitchat`（≤40 字）→ `doubao-seed-character-251128`，其余 → `qwen-plus`；首包前失败自动互备（`model_call_log.fallback=true`），流已吐字不重连。`LlmChunk.end` 携带实际模型名贯穿到 done 帧。E2E 实测：短聊 doubao 1965ms、长答 qwen 1403ms，账单表 provider/model/route 全对。
- **配置脱敏**：`application-dev.yml` 的 PG/163 明文口令改为空默认值 + `keys.local.txt`（gitignore）承接 + `env-dev.ps1` 注入，为推送公开仓库扫清障碍。

### 数据库（线上 glimmer 库已应用）
- V2 迁移：`app_user` 加 `email`(unique 部分索引)、`password_hash`；`device_id` 改可空。幂等，已在目标 PG 实例执行成功（PG 16.2 + pgvector）。
- 同步落 `schema.sql`（新建库一致）。

## 安卓本轮改动
- 工具链：AGP 8.3.0-alpha01→**8.2.2**（稳定版；用户 Android Studio 支持上限为 8.3.0-alpha01，IDE 不认识 8.3.2 正式版，经用户反馈回退），Gradle wrapper 8.3→**8.6**，Java 8→**11**（Room/泛型匿名类需要）。
- 依赖：retrofit2 + converter-gson + okhttp-sse + room + security-crypto（EncryptedSharedPreferences）。
- 分层：`core/SessionStore`(令牌加密)、`net/{ApiClient,GlimmerApi,ChatStreamClient}`、`model/Models`、`data/{GlimmerDb,dao,ChatRepository}`、`ui/{Login,Chat}Activity`+`ChatAdapter`。
- 视觉：OLED 纯黑（`glimmer_bg=#000`）+ 暖微光强调 `#D9A05B`；双气泡流式（assistant 尾部呼吸光标）。
- 网络：debug→`http://10.0.2.2:8080/`，`network_security_config` 仅放行模拟器/本机明文，生产强制 HTTPS。
- 登录：邮箱验证码注册 + 密码登录（与服务端契约一致）。
- `RefreshAuthenticator`：401 → refresh 换新 access → 重放一次（`X-Retried` 防环，auth 域不重试，裸客户端防递归）。
- `syncMessages` 增加游标感知重载：Room 读取全部挪后台线程（原主线程 `cursorOf` 会 IllegalState）。

## H5 原型直连（LIVE 模式）
- 新增独立 script 块（原演示轨零改动）：右上角 ◍ 悬浮按钮 → 登录/注册面板（base/邮箱/验证码/密码）。
- `sendText` 运行时接管：LIVE 开启 → fetch POST + ReadableStream 手解 SSE 帧（meta/delta/memory_ref/done/error），复用气泡+呼吸光标渲染；图片理解未上线，如实提示。
- 令牌 localStorage 持久化 + 401 自动 refresh 重放。
- 验证：浏览器（127.0.0.1:5500 托管）→ 8080 真服务全链路通过。

## 踩过的坑（已修，留档防回归）
1. pwsh `Set-Content -Encoding utf8` 写 mapper 带 **BOM** → javac 报非法字符。改 `[IO.File]::WriteAllText(..., UTF8Encoding(false))`。
2. Boot 4.1 不再传递 `jackson-datatype-jsr310` → `JsonUtils` 去掉 JavaTimeModule 依赖。
3. 测试加载了 `profiles.active=dev`，`application-dev.yml` 的 PG 数据源穿透 H2 → 测试 `application.properties` 顶回 `spring.profiles.active=test`。
4. Spring AI 2.1：base-url 缺 `/v1` + 默认模型 gpt-5-mini 未覆盖（见上）。
5. 安卓 `EncryptedSharedPreferences.create` 新签名用 `MasterKey` 对象；泛型匿名类需 source 11。
6. **PS 5.1 读无 BOM 的 UTF-8 .ps1 按 GBK 解码**：行尾全角 `）`（EF BC 89）+ LF 是非法 GBK 序列，**换行被吞、下一行并入注释**——env-dev.ps1 的默认值行就这样静默失效。规则：所有 .ps1 必须存 **UTF-8 with BOM**（write/edit 工具产无 BOM 文件，编辑 ps1 后必须补 BOM）。

## 图片理解 + 记忆徽标（已上线，commit e7f1dc7）

P0 最后一块拼图，全栈打通并模拟器实测：

| 环节 | 实现 | 实测 |
|---|---|---|
| 上传 | `POST /api/uploads`（multipart，jpg/png/webp/gif ≤5MB）→ 本地 `data/uploads/{uid}/{yyyyMM}/{uuid}.ext` | 3.5KB png → `{"url":"/uploads/2/...png"}` ✓ |
| 回读 | `/uploads/**` 静态映射（UUID 文件名不可枚举；签名 URL 留 M4） | curl 200 / 字节一致 ✓ |
| 推理 | `ChatSendDTO.imageUrl` → 最后一条 user 消息挂 Media（Spring AI 自动转 **base64 data URL**，本机开发无需公网回调地址）→ `qwen3-vl-plus`；vision 请求**不降级豆包**（角色模型不吃图） | 「帮我看看这张图」→ 橙圆+蓝三角描述准确、保持知晚文风 ✓ |
| 落库 | `message.kind='image'` + `content_meta={"image":url}`（历史同步可回显）；assistant meta 记 `route:'vision'` | id74/75 查询确认 ✓ |
| 安卓 | 📎 → PhotoPicker → **端侧压缩**（长边≤1280、JPEG≤500KB）→ 上传 → 流式；自写 NetImage（LruCache+tag 防错位），未引 Glide | 模拟器选图发送，视觉回复上屏 ✓ |
| 徽标 | SSE `memory_ref` → 流式气泡上方「◈ 想起 N 件事」（琥珀 glow） | 英文问考试 → 召回中文记忆 + 徽标点亮 ✓ |
| 衰减 | `MemoryDecayJob` 每日 04:30 `heat *= 0.995`（pinned 豁免，地板 0.01） | 编译+测试通过，cron 待自然触发 |

顺手修的坑：
- **memory_ref 载荷是 JSON 数组**，安卓旧代码统一 `getAsJsonObject()` 解析 → 「协议解析失败」上屏。改为按事件分支解析。
- **Spring AI audio/image 家族自动装配**：`spring.ai.model.embedding=openai` 会连带装配 audio.speech（api-key 为空直接炸整个上下文，测试 17/17 全挂）。显式 `chat/embedding=openai`，audio/image/moderation=none。
- 账号 DashScope compatible-mode **没有 qwen-vl-plus/qwen-vl-max**（404 Model not exist），实测可用 `qwen3-vl-plus`。
- AVD 丢失后用 480 字节的 config.ini 手建（system-images/android-36/google_apis/x86_64 + pixel_8）。

## 幻觉把控 + SSE 泄露面（已上线，commit 0f59bc0）

**防幻觉（陪伴产品编造"你说过…"比冷漠更伤信任）**
- chat system prompt 尾部统一挂【事实纪律】addendum：了解范围=记忆条目+本次对话；用户没提的职业/关系/健康不得断言，好奇用问句；人格背景≠用户信息。
- vision 加第 4 条：只描述确实可见内容，不得由图推断身份/所在地/职业/身体状况。实测（诱导问"你记得我做什么工作的吗"）→「你没说过呢。我只知道你最近在准备数据结构的考试。」——拒编造 + 只引用真实记忆 ✓
- 提炼 prompt 新增规则 5：转述他人/fictional 讨论/假设句（"如果我养猫"）不提取，宁缺毋滥。
- vision 请求在网关层钉死 qwen 端（`primary()` 短路）：starter 默认模型不吃图、豆包兜底会**静默丢图**——比报错更危险的幻觉源。

**SSE/日志泄露面**
- `memory_ref` 载荷从记忆原文数组 → `{"count":N}`：原文属服务端加密存储的敏感面，不经 SSE 明文下发（安卓徽标只需条数）。实测 UI「◈ 想起 2 件事」正常。
- SSE `error` 事件：BizException 保留业务文案，未知异常一律固定话术（堆栈/内部信息只进服务端日志）；安卓侧协议解析错误文案不再携带 data 原文（此前「协议解析失败: […记忆原文…]」就是现成泄露）。
- dev 环境 `mapper` 包日志降 WARN：MyBatis debug 的 `==> Parameters` 带对话明文/密文与记忆正文。run-hard.log 审计：SQL 参数行 0、用户事实关键词 0 ✓
- care 日志去掉回复正文（debug 只留 msgId）。

**记忆记账（顺带补的衰减误伤）**
- `memory_item.last_used_at`（V5 迁移已执行）：召回命中即 touch；每日衰减豁免 24h 内被用过的记忆——热记忆不会被时间曲线误杀。

**账号**
- 真实邮箱注册 E2E 已由用户验证（spring_dev_ljw@163.com，凭据入 keys.local.txt REAL_*，不进库）。

## 存储加密收口（已上线，commit 0f5458c）

先做了全库明文审计，结论：**message.content_enc / memory_item.summary_enc / persona.prompt_enc 从 M1 起就是 AES-256-GCM 密文**（实测 95 条消息 0 明文、DB 直查全是密文头），真正的残余泄露面是两处漏网 + 一个缺口：

- **memory_item.keywords（漏网①）**：LLM 提炼的人名/宠物名/地名实体词以 TEXT[] 明文落库——"布丁""三花"这类恰恰是最敏感的实体。→ 新增 `keywords_enc BYTEA`（V6），提炼写密文，tags 保持明文（固定枚举无个人信息，且召回过滤要用）。存量 5 行由一次性迁移 runner 收编（`GLIMMER_MIGRATE_PLAIN=1` 启动一次，跑完自动不再触发）。
- **memory_outbox.last_error（漏网②）**：重试错误位原来存 `abbreviate(异常/模型输出)`，可能带记忆 JSON 片段。→ 只存异常类名+消息哈希，日志同样不落原文。
- **密钥轮换缺口**：原来密文不带任何密钥标识，换 key 即全库变砖。→ 密文格式升级 **kid||iv||ct**（头部 8 字节主密钥指纹），`decrypt` 双格式回退（GCM 认证标签保证不误判），**存量旧格式零迁移照常可读**（实测 42 条消息新旧混存全部解出）。`KeyRotationRunner`：设 `GLIMMER_AES_KEY_PREV=旧钥` 单实例启动一次即完成四表重加密，幂等可重跑。

回归验证：同步 API 42/42 无 null、记忆召回命中「布丁」正常、memory_ref 只发 count、UI 历史渲染正常。

## RAG 知识库 + 流程编排（已上线，commit 5bac0ea）

引入两个正规军框架（版本矩阵实测对齐：SAA 2.1.0.1 ↔ Spring AI 2.1.0；agentscope 2.0.5）：

- **知识库（agentscope simple RAG）**：`SimpleKnowledge + InMemoryStore`，3 个领域文件（情绪疏导/危机转介/陪伴分寸）切成 33 块；embedding 走 `SpringAiEmbeddingAdapter` 复用现有 text-embedding-v3，**排除了 agentscope 自带的 dashscope/ollama/openai/qdrant 等重 SDK**（2C4G 只留模型层）。聊天与关怀双链路注入，注入带【陪伴知识】纪律（方法≠用户事实）；加载在 ApplicationReady 后台线程，embedding 挂了自动降级不拖主链路。
- **实测效果**：失眠→先共情再开放式探因（不再上来给建议）；危机信号→"我很担心你/想听你说"接住不回避；知识缺失时行为不劣化。
- **主动消息（Spring AI Alibaba Graph 编排）**：care 管线从过程式重构为 StateGraph：`gate(日限/忽略冷却) → recall(记忆+RAG关怀知识) → generate → critic(去引号/限长/空拦) → persist`，skip 走 `logskip` 统一记账。实测：`来啦，最近数据结构考试和姐姐要来住的事，都还顺吗？我在。`——知识注入替代了原来写死的提示词尾巴，且**记忆全部真实**（考试/姐姐都是提炼出来的事实）。
- **顺带修复**：care_task.result 列 VARCHAR(24) 装不下新观测值（`suppressed:daily_cap`）导致整条 skip 记账静默失败——列加宽 48，远端已 ALTER，schema.sql 同步。

## 会话列表（双端已上线，服务端 commit 见 master 最新）

- 服务端：`POST /api/conversations` 显式新建空会话；`ChatSendDTO.forceNew` 让首条消息跳过「一人格一线程」复用，真正开新线程。
- 安卓：`ConversationsActivity`（标题+人格+条数+相对时间「今天 12:43 / 昨天 / N 天前」），聊天页右上「☰ 对话」入口、「＋ 新对话」直达空态。实测链路：新建 → 空态欢迎 → 首条消息落新会话（id=17，count=2）→ 列表刷新可见。
- 安卓仓 `D:\workspace\java\gw` **已推送** https://gitee.com/winterFly/glimmer-andriod （master cbe3aed，含 README 文案；`local.properties`/日志未入库）。
- 安全审计（2026-12-07）：全历史扫描确认**无任何口令/API Key 入库**；真实 DB 主机 IP 曾出现在 3 个文件的历史版本，已 filter-branch 重写 + 强推清除（`PG_HOST/PG_USER` 改由 keys.local.txt + env-dev.ps1 注入，yml 默认 127.0.0.1/postgres）。

## 功能收尾波（M2/M3 全量上线，2026-12-07，服务端 4d34f8c + 0a22222，安卓 a0a6c2b）

PRD 剩余功能全部开发完（人设金标集评测按要求后置）。**回归测试 17/17 绿**。

### 账号闭环
- 忘记密码：`POST /api/auth/password/reset`（scene=reset 验证码 + 新密码）；重置后 `revokedBefore` 全端下线（已 E2E）。
- 登出：`POST /api/auth/logout` 吊销 access(jti)+refresh；实测安卓登出后旧 token `/api/user/me` → 401 ✓。
- 安卓：登录页「忘记密码？」→ `ResetPasswordActivity`（找回微光）；⋯菜单/设置页双登出入口（带确认）。

### 记忆管理（安卓 `MemoriesActivity`）
- `GET /api/memories`、`GET /api/memories/search?q=&topK=`、`POST /api/memories/{id}/pin`、`DELETE /api/memories/{id}`（R 信封 + VO，解密走 CryptoService）。
- 实测：列表（钉住📌/模态标签/热度日期）、语义搜索（相似度%角标）、长按菜单钉住/删除（删除二次确认）。

### 设置（安卓 `SettingsActivity`）
- `GET/PUT /api/settings`：默认人格 chips、主动关怀开关、免打扰时段（跨午夜正确）、每日上限步进器。
- care 闸门升级为用户级优先：`suppressed:user_off / quiet_hours / daily_cap`（user_off 已实测落 care_task）。
- 人格一致性：PUT settings 同步 `app_user.persona_code`（聊天页 /me 初选）；语音缺省人格也读 app_user。

### 账单（安卓 `BillingActivity`）
- `GET /api/billing/summary?from=&to=`（≤92 天窗口，按天×provider×kind 聚合）。实测：90 次调用 / 6.4w tokens / doubao·qwen 明细。
- 已知：单价未配置 → 预估成本 ≈0（上线前在配置里补 `costPer1k`）。

### 语音通话（协议 v1，双端上线）
- 服务端：`/ws/voice?token=`（**@EnableWebSocket 必须**）；上行 say/cancel，下行 meta/delta(t)/sentence(t)/audio_begin(seq)/done(totalMs)/error(msg) + **二进制 PCM16 mono 24000**。
- TTS = DashScope **Qwen3-TTS-Flash-Realtime**（OpenAI-Realtime 事件协议：session.update→input_text_buffer.append/commit→response.audio.delta base64；用 `tools/TtsWirePeek.java` 裸 JDK WS 探明）。**reactor-netty WS 客户端在本机收不到入站事件**，改 `java.net.http.WebSocket` + Flux.create 桥接。
- 管线：LLM 流按句切（≥8 字，40 字软切逗号兜底）→ **句级并行合成、按序播放**（SentenceAudio 队列）→ 首包 `firstDelta≈0.8s / firstAudio≈1.4s`。
- barge-in：`Turn.cancel()`（llm dispose + 队列 dispose + 清）→ 服务端 **76ms** 收尾，半句落库 `content_meta.barge_in=true`（已实测）；安卓端同时 `AudioTrack.pause+flush` 立即静音。
- 安卓 `VoiceActivity`：okhttp WebSocket（`VoiceWsClient`）+ AudioTrack MODE_STREAM 24000 阻塞写自然节流 + 双向字幕流式 + 「🛑 打断」；实测接通/长故事流播/打断「好，你说」全链路 ✓。一期 ASR 端侧（文本即说话），后续接 SpeechRecognizer 不改管线。
- voice 会话复用同一活跃线程（0a22222），不再每轮新开会话。

### 调试工具（glimmer-server/tools，均已入库）
- `VoiceWsPeek.java`：单文件 JDK WS 端到端（首包耗时/帧数/barge 模式）；`TtsWirePeek.java`：DashScope 协议探针。
- 教训固化：**PowerShell 文本 cmdlet 绝不往返改 .java**（BOM/GBK 损坏），统一走编辑器工具。

## 决策记录（2026-12-07 追加）
- **图片存储走服务器本地磁盘，一期不接 OSS**：dev `./data/uploads`，prod `/photo`（`GLIMMER_UPLOAD_DIR` 可覆盖；部署时 `mkdir -p /photo` 并授权运行用户）。命名 `/uploads/{userId}/{yyyyMM}/{uuid}.jpg`，回读 `/uploads/**`（WebMvcConfig 映射，随机文件名不可枚举；签名 URL 鉴权仍在 M4 清单）。顺手清掉了 prod yml 里遗留的 `spring.jpa` 配置块（项目无 JPA）。
- 功能缺口盘点（用户问「还差哪些」）：P0 剩 **端侧 ASR**（现在语音是打字即说话，接 SpeechRecognizer 喂现有 say 协议即可）与 **TTS 预热压 ≤800ms**；P1/P2 剩 关怀实时推送、图片描述二次 embed、uploads 签名鉴权、金标集评测；上线前 部署收紧（HTTPS/域名/真密钥/删冒烟账号/改 PG 口令/账单单价）+ 录音权限 UI + 隐私政策 + 图标启动页 + CI/压测/告警。
- **表情包回复（参考 crush-cupid，8d9acd6 / 6bc74da）**：不走它的 Spring AI `@Tool` 方案——闲聊路由的豆包角色模型无 function calling；改为**提示词标记协议**：模型写 `[[sticker:情绪词]]`，`StickerStreamFilter` 边流边查池替换真实 URL，模型全程接触不到链接。素材用 zhaoolee/ChineseBQB（jsdelivr CDN，构建期预生成 manifest：16 情绪×40 图；参考仓库自带 manifest 主题名双重编码乱码，弃用，自拉 GitHub trees API 生成）。**豆包 chitchat 链路实测 0/3 遵从协议，不注入表情规则**（表情包为 Qwen 主链路特性）。历史注入与 TTS 分句前 `StickerMarkers.sanitize` 清洗标记/裸 URL（吸收参考项目线上事故：未清洗时模型模仿裸 URL、TTS 念链接）。端侧 `ImageDecoder+AnimatedImageDrawable` 原生播 GIF，零新增依赖。本地扩展：`<upload.dir>/stickers/<情绪>/` 目录即插即优先于内置池。
- **自定义人格（UGC persona）**：persona 表启用预留的 `status='ugc'` + `user_id`（V3 迁移已执行）。设定文本 AES-GCM 密文落库、`GET /api/personas/{code}` 仅本人 ugc 回显明文（official 设定是平台 IP 不外泄）。引用校验 `validateUsable`（official 或本人 ugc）挂在会话创建/默认人格两处，防越权引用他人角色。模板库 `resources/persona/templates.json`（6 套：温柔学姐/元气发小/高冷毒舌/沉稳导师/治愈小猫/段子搭子，含完整人设设定纪律）。删除人格=物理删，旧会话 personaCode 悬空回落默认助手（历史消息不丢）。端侧：人格栏「＋」→ PersonaEditActivity（模板预填/emoji 头像/保存自动刷新）；自建长按→编辑（详情回显）/删除确认。E2E 全过：创建→回显→设默认→聊天生效（电台主播人设注入）→长按菜单；单测 +6（所有权/审核/解密，mockito）。

## 待办 / 需你侧动作
- [x] **Ark 控制台激活豆包模型**：已激活（2026-12-06）。实际可用版本 `doubao-seed-character-251128`，验证脚本 `scripts/check-ark.ps1`。
- [x] `git init` + 首提交：**已推送** https://gitee.com/winterFly/glimmer （`keys.local.txt` gitignore，密钥审计干净）。
- [ ] 记忆条目**拆分粒度**观察：qwen 倾向把多事实压成 1 条 summary（关键词全但单条长）；金标集阶段调 extraction prompt。
- [ ] care MVP 只走"下次打开可见"；实时推送（Android 前台服务/WebSocket）等 M4。
- [x] ~~`memory_item.heat` 衰减定时任务~~（MemoryDecayJob 每日 04:30，e7f1dc7）
- [ ] 图片理解 M2 增强：对视觉描述二次 embed 入记忆（现在图片内容不进长期记忆，只留 caption）；/uploads 签名 URL 鉴权（M4 与域名收紧一起做）。
- [x] ~~注册全链路 E2E~~（用户 2026-12-07 用 spring_dev_ljw@163.com 真实收码验证通过；smoke 用户 uid=2 暂留作回归数据，上线前清理）。
- [x] ~~安卓 401→refresh 重放~~（RefreshAuthenticator 已实现）
- [x] ~~安卓装到模拟器联调~~（三人格 APK 已装 emulator-5554）
- [x] ~~M1 后半：会话列表 UI / 多会话切换~~（已上线）；~~忘记密码/登出、记忆管理、设置、账单、语音通话页~~（2026-12-07 收尾波全部完成，见上节）。
- [ ] 人设金标集（100 条）评测（用户要求后置）。
- [ ] 账单单价配置（现 cost_est=0）；语音首包继续压（TTS 连接复用/预热，目标 text→firstAudio ≤800ms）。
- [x] ~~安卓仓远端待定~~（已建 https://gitee.com/winterFly/glimmer-andriod 并推送 master）。

## 本地一键跑（dev）
```powershell
# 服务端
cd glimmer-server; .\scripts\env-dev.ps1; .\mvnw spring-boot:run   # 自动执行 schema.sql
# 安卓
cd gw; .\gradlew :app:assembleDebug   # 或 Android Studio 运行；模拟器访问宿主 10.0.2.2:8080
```
