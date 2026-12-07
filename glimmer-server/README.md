# 微光 glimmer-server

**深夜里，总有一点光是留给你的。** —— AI 情感陪伴应用的后端：流式对话、长期记忆、RAG 陪伴知识、主动关怀、语音通话、双供应商路由与用量账单，为 2C4G 级部署设计（无 Redis，Caffeine 本地缓存 + 虚拟线程）。

- 安卓客户端仓库：[glimmer-andriod](https://gitee.com/winterFly/glimmer-andriod)（双端同步开发）
- 设计与进度文档：`../weiguang-*.md`（PRD 摘要、库表设计、M1 状态流水）

## 能力一览

| 模块 | 说明 |
|---|---|
| 账号 | 邮箱验证码注册 / 密码登录 / JWT 双令牌 + jti 吊销缓存 / 忘记密码（重置后全端下线）/ 登出吊销 |
| 对话 | SSE 流式回复，三人格（知晚·倾听 / 予澈·分析 / 雨停·陪伴），会话列表多线程，图片理解（视觉消息），表情包回复（Qwen 链路） |
| 记忆 | 对话后异步提炼长期记忆（pgvector 1024 维语义检索），热度每日衰减，钉住/删除管理 API |
| RAG | 陪伴知识库（情绪疏导/危机转介/陪伴分寸）注入聊天与关怀双链路，缺失自动降级 |
| 关怀 | 定时扫描主动消息（StateGraph 编排：闸门→回忆→生成→审校→落库），用户级开关/免打扰时段/日限 |
| 语音 | WebSocket `/ws/voice`（协议 v1）：LLM 按句切分流式 + Qwen3-TTS 句级并行合成 + PCM16/24kHz 二进制下行，支持打断（barge-in，服务端 76ms 收尾，半句落库） |
| 安全 | 对话与记忆 AES-256-GCM 信封加密（CryptoService 唯一入口）、内容审核闸门、防幻觉提示词纪律 |
| 账单 | `model_call_log` 按天×供应商聚合，闲聊/长答双路由 + 首包前失败互备 |
| 自定义人格 | 用户可创建/编辑/删除自己的角色（模板库一键预填：6 套人设设定）；设定 AES-GCM 密文落库、仅本人可回显；会话/默认人格引用校验防越权；删除后旧会话回落默认助手，历史不丢 |
| 表情包 | 模型只写 `[[sticker:情绪词]]`，服务端流式替换为真实图 URL（ChineseBQB 素材经 jsdelivr CDN，16 情绪 × 40 图内置 manifest；`<upload.dir>/stickers/<情绪>/` 本地池优先）。历史注入与 TTS 前一律清洗标记/裸 URL——模型全程接触不到链接，杜绝编造与朗读 |

## 版本基线（固定，勿随意混搭）

| 组件 | 版本 | 说明 |
|---|---|---|
| Java | 21 | 虚拟线程 `spring.threads.virtual.enabled=true` |
| Spring Boot | **4.1.0** | Boot 4 中 web starter 更名为 `spring-boot-starter-webmvc` |
| Spring AI | **2.1.0** | 与 Boot 4.1 配套线；整线同升，不混搭 |
| Spring AI Alibaba | 2.1.0.1 | Graph 编排（关怀管线）+ starter 对齐 AI 2.1.x |
| MyBatis-Plus | **3.5.19**（`mybatis-plus-spring-boot4-starter`） | 持久层唯一 ORM；**不用 JPA/Flyway**，pgvector 走自写 TypeHandler |
| PostgreSQL | 16 + pgvector | 独立数据库 `glimmer`，表在 `public` |
| schema 管理 | `db/schema.sql`（幂等）+ `db/upgrades/V{n}__*.sql` | dev 启动自动执行；prod 手动 `psql -f`；规则见《weiguang-db-design.md》§8 |

## 快速开始

```powershell
# 1) 准备密钥文件 glimmer-server/keys.local.txt（已 gitignore，勿提交）：
#    GLIMMER_QWEN_API_KEY=sk-...   GLIMMER_DOUBAO_API_KEY=ark-...
#    PG_HOST=...  PG_USER=...  PG_PASSWORD=...  MAIL_USERNAME=...  MAIL_PASSWORD=...
# 2) 注入环境变量并启动
.\scripts\env-dev.ps1
.\mvnw spring-boot:run          # dev profile：自动幂等执行 db/schema.sql
# 3) 回归（单测不依赖外部服务）
.\mvnw test
```

新环境一键建库：`java -cp <pg驱动jar> tools/DbInit.java <host> glimmer <user> <pass> src/main/resources/db/schema.sql`

## 环境变量

| 变量 | 用途 | 默认 |
|---|---|---|
| `GLIMMER_QWEN_API_KEY` | Qwen（DashScope OpenAI 兼容）主对话/视觉/embedding | 空 |
| `GLIMMER_QWEN_BASE_URL` / `GLIMMER_QWEN_MODEL` | 接入点 / 对话模型名 | compatible-mode / qwen-plus |
| `GLIMMER_EMBED_MODEL` | 向量模型名 | text-embedding-v3 |
| `GLIMMER_DOUBAO_API_KEY` / `GLIMMER_DOUBAO_MODEL` | 豆包 Character（闲聊路由目标） | ark 端点 / doubao-seed-character-251128 |
| `GLIMMER_TTS_*` | Qwen3-TTS-Flash-Realtime（语音下行） | 复用 Qwen Key |
| `GLIMMER_AES_KEY` | 对话/记忆 AES-256-GCM 密钥（32B Base64） | dev 弱默认，**生产必须注入** |
| `GLIMMER_UPLOAD_DIR` | 聊天图片存储目录（一期本地磁盘，不接 OSS） | dev `./data/uploads`；prod `/photo`（部署前 `mkdir -p /photo` 并授权运行用户） |
| `PG_HOST` / `PG_DB` / `PG_USER` / `PG_PASSWORD` | PG 连接 | `127.0.0.1` / glimmer / `postgres` / 空；**真实值只走 keys.local.txt + env-dev.ps1，仓库不落任何环境明文** |
| `MAIL_USERNAME` / `MAIL_PASSWORD` | 163 SMTP 验证码 | dev 由 env-dev.ps1 注入 |

## 接口速览（R&lt;T&gt; 信封，`code=0` 成功；分页返回裸 `PageResult`）

```
POST /api/auth/register|login|refresh|logout|password/reset   GET /api/auth/code?scene=
GET  /api/user/me          POST /api/chat/stream (SSE)         GET/POST /api/conversations
POST /api/uploads (图片)    GET /api/memories|/search           POST /api/memories/{id}/pin   DELETE /api/memories/{id}
GET/PUT /api/settings      GET /api/billing/summary?from=&to=  GET /api/personas
WS   /ws/voice?token=      上行 say/cancel；下行 meta/delta/sentence/audio_begin/done/error + 二进制 PCM16 mono 24000
```

## 约定

- 分层：Controller 只做参数与信封；业务一律 `service` 接口 + `impl` 实现；DTO 入 / VO 出，实体不出层；LLM 推理统一封装在 `infra/llm`。
- 统一返回 `R<T>`，**禁用 ResponseEntity 裸奔**；异常走 `GlobalExceptionHandler`（SSE 已提交时由流内 error 帧兜底）。
- 加密只走 `CryptoService`；日志降敏（mapper 层 WARN，避免对话明文进 SQL debug 日志）。
- 缓存只走 Spring Cache 抽象（Caffeine）；Redis 引入条件见《weiguang-tech-stack.md》§3.6。
- 密钥纪律：任何真实主机/口令/API Key 不进 Git；提交前跑一次 `git grep` 敏感值审计。
