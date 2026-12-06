# 微光 M1 研发状态（服务端 + 安卓 双轨）

> 更新：2026-12-06 21:15 ｜ 本轮目标：邮箱注册改造 + M1 文本主链双端跑通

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
- V2 迁移：`app_user` 加 `email`(unique 部分索引)、`password_hash`；`device_id` 改可空。幂等，已在 127.0.0.1 执行成功（PG 16.2 + pgvector）。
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

## 待办 / 需你侧动作
- [x] **Ark 控制台激活豆包模型**：已激活（2026-12-06）。实际可用版本是 `doubao-seed-character-251128`（`260628` 仍 ModelNotOpen），配置/路由已按 251128 落地，验证脚本 `scripts/check-ark.ps1`。
- [x] `git init` + 首提交：**已推送** https://gitee.com/winterFly/glimmer （master，100 文件；`keys.local.txt` 已 gitignore；dev yml 的 PG/163 口令已脱敏为空默认值，真实值走 keys.local.txt → env-dev.ps1 注入）。
- [ ] 注册全链路 E2E：需能读 163 邮箱验证码；当前用 `tools/MkUser.java` 直插了一个已知密码用户 `smoke-winterfly@163.com`（密码见 keys.local.txt 的 SMOKE_PASSWORD，联调中，收尾后删除）。
- [x] ~~安卓 401→refresh 重放~~（RefreshAuthenticator 已实现）
- [ ] 安卓装到模拟器，用冒烟账号联调本地服务端（8080 dev 实例已在跑）。
- [ ] M1 后半：会话列表 UI / 多会话切换、人设金标集（100 条）评测。

## 本地一键跑（dev）
```powershell
# 服务端
cd glimmer-server; .\scripts\env-dev.ps1; .\mvnw spring-boot:run   # 自动执行 schema.sql
# 安卓
cd gw; .\gradlew :app:assembleDebug   # 或 Android Studio 运行；模拟器访问宿主 10.0.2.2:8080
```
