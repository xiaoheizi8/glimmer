# 微光 · 开发计划 V1

> 输入：PRD（6 周 MVP）· [选型](weiguang-tech-stack.md) · [DB 设计](weiguang-db-design.md) · H5 原型 · glimmer-server 现状。
> 制定日 2026-12-06（周六）。节奏假设：1~2 人全职，后端主线程优先，Android 并行。

## 0. 现状盘点

**已就绪（不用再动）**
- ✅ H5 高保真原型——四大页面 + 流式/打断交互就是验收基准
- ✅ 版本基线整线验证：Boot 4.1.0 + Spring AI 2.1.0 + MyBatis-Plus 3.5.19，构建全绿
- ✅ 数据库落成真库：PG 16.2 + pgvector，10 表 1 视图，HNSW 索引，向量读写冒烟通过
- ✅ 模型 Key 实测：**qwen-plus 对话通**、**text-embedding-v3 通且支持 dimensions=1024**（和 schema 维度对上了，RAG 地基成立）
- ⚠️ 豆包 Key 有效但**账号未开通模型服务**（`ModelNotOpen`）——去 Ark 控制台开通 `doubao-seed-character-260628`，不阻塞 MVP

**空白**：服务端业务代码为零（只有骨架和配置）；Android `gw` 工程是模板；部署链路未通。

## 1. 总节奏

```mermaid
gantt
  dateFormat  YYYY-MM-DD
  section 收尾
  M0 整备(开通/评估/git)      :m0, 2025-12-07, 3d
  section MVP
  M1 文本对话主链             :m1, after m0, 12d
  M2 记忆+图片+审核           :m2, after m1, 12d
  M3 语音链路(服务端段)       :m3, after m1, 12d
  MVP 联调验收                :crit, after m2, 4d
  section V1.0
  M4 豆包路由+账单+部署加固   :m4, after m3, 14d
  section V1.5
  M5 主动关怀+看板            :m5, after m4, 20d
  section 客户端(并行)
  Android 修复+四屏移植       :a1, 2025-12-07, 14d
  SSE/Room同步/Vosk           :a2, after a1, 18d
```

要点：M2 与 M3 可并行（两条链在 service 层解耦）；语音端到端 ≤1s 是**双端指标**，服务端段先在 M3 用测试客户端压预算，MVP 验收前与真机联调。

## 2. 里程碑与任务分解

### M0 整备（本周内，~1 人日 + 等开通）
| 任务 | 产出 |
|---|---|
| git 初始化首提（`keys.local.txt` 已 ignore ✓） | 干净仓库 |
| Ark 控制台开通 character 模型 | `env-dev.ps1` 跑通豆包冒烟 |
| 确认 Qwen-VL / TTS 实际型号名（选型 §5-1 遗留） | application.yml 模型名落定 |
| 内容安全二选一（阿里绿网 vs 豆包审核）并开通 | 审核 SDK 依赖进 pom |

### M1 文本对话主链（W1–2）——跑通 PRD 3.1 全链路
| # | 任务 | 关键点 | 验收 |
|---|---|---|---|
| 1.1 | 邮箱验证码注册/登录 + JWT（access/refresh，Redis 替身=Caffeine） | `POST /api/auth/code/send` `/register` `/login` `/refresh` | 新邮箱 3 分钟内完成注册并拿到身份 |
| 1.2 | 会话/消息 REST + 游标同步 | `id > cursor`，`client_msg_id` 幂等 | 断网重连不丢不重 |
| 1.3 | **SSE 聊天管线**：prompt 组装（persona+最近 N 轮+记忆占位）→ ChatClient.stream → 边推边落库 | 虚拟线程 + Reactor→SSE 桥接 | 流式首包 p95 ≤1.2s（服务端段） |
| 1.4 | AES-256-GCM：`EncryptedByteArrayTypeHandler` + 密钥从 `glimmer.crypto` 注入 | 解密只在内存 | DB 里 `content_enc` 全密文 |
| 1.5 | 「顾文」persona prompt v1 + 金标回复集 100 条 | 人设一致性基线 | 金标评测 ≥90/100 再进 M2 |
| 1.6 | `model_call_log` 埋点切面 + MP 分页 | 账单前置 | 每次调用可查 token/延迟 |
| 1.7 | H5 原型接真 API（改 baseURL + SSE） | 原型变验收工具 | 浏览器里完整聊一轮 |

### M2 记忆 + 图片 + 审核（W3–4）
| # | 任务 | 验收 |
|---|---|---|
| 2.1 | 记忆抽取管线：会话结束/每 20 轮触发摘要→事实抽取→embedding→`memory_item`；`memory_outbox` worker + 重试去重 | 写入不阻塞对话（p99 增耗 <50ms） |
| 2.2 | 检索注入：`<=>` 近邻 + 阈值 0.72 + heat 衰减 + pinned，SSE `memory_ref` 事件 | 提及过的宠物在新会话被自然引用 |
| 2.3 | 记忆 REST（列表/搜索/置顶/删除，搜索走明文 keywords） | 原型记忆页全功能接真 |
| 2.4 | 图片链路：压缩校验→Qwen-VL→caption+双向量 | 发一张图能得到"顾文式"回应 |
| 2.5 | 输入/输出双向审核（红线：输出先审后推 or 推审并行） | 违规样本拦截率 100%，正常误杀 <2% |
| 2.6 | 衰减定时任务（heat × decay_daily） | 三个月前记忆沉底可测 |

### M3 语音链路服务端段（W3–5 并行）
| # | 任务 | 验收 |
|---|---|---|
| 3.1 | WS `/ws/voice` 协议 v1：音频帧/控制帧（cancel/barge_in）/事件（asr_partial 预留） | 协议文档 + 双端实现一致 |
| 3.2 | TTS 流式接入（SAA dashscope starter 或自研客户端，M0 定） | 首包 ≤300ms |
| 3.3 | **句级流水线**：LLM token 流→断句缓冲→逐句 TTS→音频块下发 | 文本进→首声出 ≤800ms（服务端段，内网压测） |
| 3.4 | 打断处理：收到 cancel → 中断生成 + flush；`channel=voice` 会话落库 | 打断到静音 <150ms |
| 3.5 | 服务端测试客户端（复用 H5 加 WS 或 pwsh 脚本） | 3.3 指标自动化可跑 |

### M4 V1.0 加固（W7–8）
豆包路由+降级（依赖开通）、动态阈值调优；账单 API（`v_cost_daily`）接原型「我的」；部署：compose+nginx+TLS+`pg_dump` 每晚备份+日志轮转；压测 200 并发 SSE（2C4G 极限摸底）；崩溃恢复演练。

### M5 V1.5 主动关怀（W9–12）
`care_task` 调度器（`@Scheduled` 60s 扫 pending）→ 触发打分（非 LLM 为主）→ 记忆召回 → 生成 → critic（有界 ≤1 轮）→ 放行/静默；用户级退避回写 `user_setting`；推送通道（**§8 待决策，先站内轮询兜底**）；打扰-回复率看板。

## 3. API 契约草案（M1 第一周定稿，客户端据此并行）

| 端点 | 方法 | 说明 |
|---|---|---|
| `/api/auth/code/send` | POST | 邮箱验证码（register/reset；60s 限频，5min 有效，SMTP=163） |
| `/api/auth/register` | POST | 邮箱+验证码+密码 注册，返回 JWT 对 + uid |
| `/api/auth/login` | POST | 邮箱+密码 登录（BCrypt 校验） |
| `/api/auth/refresh` | POST | refresh 换新 access（rotation） |
| `/api/conversations?cursor=` | GET | 会话分页（last_message_at DESC） |
| `/api/conversations/{id}/messages?cursor=&limit=` | GET | Room 同步游标接口 |
| `/api/chat/stream` | POST→SSE | 事件：`meta`(mid/model) `delta`(text) `memory_ref`(ids) `done`(usage) `error` |
| `/api/images` | POST | multipart，返回 imageRef + caption（异步理解可选） |
| `/api/memories` `/search` `/{id}/pin` `/{id}` | GET/POST | 记忆 CRUD，搜索走 keywords |
| `/api/billing/summary?from=&to=` | GET | 账单页数据（v_cost_daily） |
| `/ws/voice` | WS | M3 协议 |

## 4. 风险登记（工程新增项）

| 风险 | 对策 |
|---|---|
| 豆包开通/审核申请周期不可控 | M0 就发起；MVP 全程可纯 Qwen 跑（选型本就如此定） |
| SSE 长连接 × 2C4G 内存 | 虚拟线程 + 单实例连接上限配置 + 压测定容（M4） |
| 人设一致性（流式+低温易跑偏） | 金标集回归每次改 prompt 必跑（1.5） |
| 语音双端指标互相甩锅 | 3.5 自动化压测先把服务端段钉死，再谈端侧 |
| `sk-` 开头百炼 key 的权限范围（ws 工作空间 key） | M0 验证流式/视觉接口同样可用 |

## 5. 本周就做（下周一上手清单）

1. 你：Ark 控制台开通 `doubao-seed-character-260628`（顺手看 VL/TTS 型号名）；git 首提交
2. 你/我：`pwsh scripts\env-dev.ps1` + 起服务，H5 原型连真后端先通 `GET /actuator/health`
3. 代码骨架第一批（我来可直接开工）：`GlimmerProperties` 绑定 + auth 模块 + entity/mapper 九张表 + SSE 聊天管线（M1.1–1.4）

> 计划基线：MVP 功能冻结 **2027-01-23**（6.5 周）；浮动主要在语音真机联调与审核策略调参。
