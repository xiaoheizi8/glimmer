# 微光 · 数据库设计（DBA 梳理）

> 配套：DDL 唯一权威版本在 [glimmer-server/src/main/resources/db/schema.sql](weiguang/glimmer-server/src/main/resources/db/schema.sql)；
> 选型上下文见 [weiguang-tech-stack.md](weiguang-tech-stack.md) §3.4/§3.5。持久层 MyBatis-Plus 3.5.19（boot4 starter），**无 JPA/Flyway**。

## 1. 设计原则

1. **一个 PG 实例到底**：业务表 + pgvector 同库（§选型 4），MVP 不引入第二存储。
2. **敏感数据默认密文**：对话正文、记忆摘要、人设 prompt 都是 `BYTEA`（AES-256-GCM，`iv||ct||tag` 打包）；**可检索性单独设计**（§5），绝不为了查询把明文落库。
3. **时间一律 `TIMESTAMPTZ`**，业务归属时区固定 Asia/Shanghai（国内首发）；`updated_at` 由应用层 MP 自动填充，不建触发器（少一段黑盒）。
4. **主键 BIGSERIAL**（`id-type: auto`，禁用 MP 雪花 id）：消息 id 兼作 Room 同步游标，必须全局单调。
5. **库级隔离**：共享 PG 服务器上建**独立数据库 `glimmer`**（同机另有 yzfy 等业务库），表放其 `public` schema，SQL 无任何库内前缀。
6. **计数/游标反范式**：`conversation.message_count`、`last_message_at` 冗余存储，列表页零 JOIN。

## 2. ER 总览

```mermaid
erDiagram
    app_user ||--o{ conversation : "1:N"
    app_user ||--|| user_setting : "配置/关怀退避"
    app_user ||--o{ memory_item : "长期记忆"
    app_user ||--o{ care_task : "主动关怀"
    conversation ||--o{ message : "正文密文"
    persona ||--o{ conversation : "P1 多角色预留"
    message ||--o{ memory_item : "source_message_id 溯源"
    app_user ||--o{ model_call_log : "账单/观测"
```

## 3. 表清单与关键决策

| 表 | 用途 | 关键决策 |
|---|---|---|
| `app_user` | P0 设备直登 | `device_id UNIQUE`；账号体系（手机/微信）V2 再加 `auth_identity` 附属表，不动主表 |
| `user_setting` | 推送 token、关怀开关、静默时段、**退避状态** | `prefs JSONB` 兜所有新开关，加配置不升表；`consecutive_ignored`/`care_cooldown_until` 把选型文档 §3.3 的用户级退避做成可持久化状态 |
| `persona` | 角色（P0 只有顾文） | 结构按 P1 多角色一次到位：`prompt_enc` 密文（核心 IP）、`voice/welcome JSONB`、`status=draft/official/ugc` 预留 UGC 审核流；`is_default` 部分唯一索引保证默认角色只有一行 |
| `conversation` | 会话 | `channel` 区分 chat/voice（语音会话计独立账单）；`(user_id, last_message_at DESC)` 支撑历史分页 |
| `message` | 消息正文 | `client_msg_id` 部分唯一索引 = **弱网重传幂等**；`kind='care'` 标记主动消息，打扰-回复率统计直接可查；元数据（token/尺寸/ASR 置信度）明文放 `content_meta JSONB`，正文密文——账单与排障不需要解密 |
| `memory_item` | 情节记忆 + 多模态档案 | 一行一记忆，`modality=text/image` 即「caption 向量 + 原图向量双写」的落点（图片行带 `attachment_key`）；`content_hash` 写入去重；`heat` 承载时间衰减，`pinned` 支撑原型「关于顾文/关于我」置顶 |
| `memory_outbox` | 记忆异步写入兜底 | 进程内队列 + 本表双保险（Redis 替身方案）；`next_retry_at` + 部分索引只扫 pending |
| `care_task` | 主动关怀调度 | `score` 落触发打分（可追溯为什么发/不发）、`result` 区分 critic 拦截 vs 静默时段压制——退避调参的全数据源；`WHERE status='pending'` 部分索引让 60s 扫描只碰活跃行 |
| `model_call_log` | 观测 + 账单 | 每次模型调用一行，`route_reason/fallback/first_token_ms` 同时喂成本看板与 SLA 监控；按月分区在百万行后再开（§7） |
| `v_cost_daily` | 账单视图 | PRD「我的-账单」直接查视图，不建汇总实体 |

## 4. 索引策略汇总

- **HNSW**（`vector_cosine_ops`，m=16 / ef_construction=64）：2C4G 的保守参数，百万向量内召回质量足够；查询侧 `hnsw.ef_search` 按 Recall@4 实测调（初始 40）。
- **GIN ×2**（keywords/tags）：记忆页搜索/过滤走明文关键词数组，**不解密**。
- **部分索引 ×3**（outbox pending、care pending、client_msg_id 非空）：只索引活跃行，写放大最小。
- 复合 B-tree 全部带 `DESC` 排序列，服务"最近优先"分页。

## 5. 加密与可检索性边界（本设计最硬的取舍）

| 数据 | 存储 | 可否服务端检索 | 方案 |
|---|---|---|---|
| 消息正文 | 密文 | ❌ | 历史搜索在**端侧 Room 明文缓存**做（仅最近 20 轮，PRD 承诺）；服务端提供游标同步 `id > cursor` |
| 记忆正文 | 密文 | ◐ | 检索=向量近邻（embedding 不算泄露明文）+ **明文 `keywords[]`** 过滤；搜索框走关键词数组 |
| 人设 prompt | 密文 | ❌ | 组装 prompt 时服务端解密进内存，不落日志 |
| 元数据/统计 | 明文 JSONB | ✅ | 账单、路由命中、SLA 全走元数据，无需解密 |

> 若产品坚持"服务端全文搜索聊天记录"，唯一诚实的方案是端侧搜索或引入密文块检索（Stem 类），MVP 不做——已列入待决策。

## 6. 向量检索落地（MyBatis 写法）

pgvector 无 JPA 后走手写 SQL + 自写 TypeHandler：

```java
// infra/typehandler/VectorTypeHandler.java：float[] <-> PGobject(type="vector")
// param.setTypeName("vector"); param.setValue("[" + 拼接 + "]");
```

```xml
<select id="searchMemory" resultType="MemoryHit">
  SELECT id, summary_enc, keywords, heat,
         1 - (embedding &lt;=&gt; #{queryVec}::vector) AS similarity
  FROM memory_item
  WHERE user_id = #{userId} AND pinned = false
  ORDER BY embedding &lt;=&gt; #{queryVec}::vector
  LIMIT #{topK}
</select>
```

- 相似度阈值（0.72）与 `heat` 加权在服务层二次排序，SQL 只管召回。
- 维度一致性：`vector(1024)` ↔ `glimmer.memory.embedding-dim`，换 embedding 模型 = 新升级脚本重建列 + 全量重嵌入（后台任务双列迁移，不断服）。

## 7. 容量估算与生命周期（重度单人测试 → 千人 DAU）

| 表 | 增速（千 DAU 估） | 保留策略 |
|---|---|---|
| message | ~4 万行/日 | 90 天后归档：情节已提炼进 memory_item，原文压缩落对象存储或 `status=archived` 批量导出删除 |
| model_call_log | ~6 万行/日 | 180 天，按月分区（`created_at` RANGE），到量再启用 `pg_partman` 或手工滚动 |
| memory_item | 千级/用户累计 | 不删；`heat` 自然衰减沉底，`pinned` 永不沉 |
| care_task | fired 后留 30 天 | 定时清理终态行 |
| 备份 | | `pg_dump -Fc` 每晚（cron），保留 14 天，异地转存对象存储 |

2C4G 磁盘按量扩；以上任何一条到量前先加监控（Actuator + `pg_stat_user_tables`）再动手。

## 8. 变更管理（不用 Flyway 的纪律）

1. **dev**：`spring.sql.init.mode=always` 跑幂等 `schema.sql`（全 `IF NOT EXISTS`，重复执行安全）。
2. **prod**：变更走 `db/upgrades/V{n}__描述.sql` 编号脚本（沿用 Flyway 命名习惯但纯手动），流程：
   `psql -f V3__add_xxx.sql` → 应用滚动发布 → 验证脚本。编号文件**只增不改**，已执行脚本永远保留。
3. **Expand-Migrate-Contract**：加列先行（旧代码兼容）→ 双写过渡 → 删列最后单独一版；杜绝破坏性变更直接上生产。
4. **回滚**：加列/加索引天然可回滚；改类型必须写 down 脚本放同目录 `B{n}__rollback_xxx.sql`。
5. 幂等脚本注意：`CREATE EXTENSION` 需库属主/超管权限——`glimmer` 库以 `yzfy` 为属主创建即可直接跑；新环境先确认**服务器装了 pgvector 二进制**（apt `postgresql-16-pgvector` 或直接用 pgvector 镜像，原生 apt 源不带）。

## 9. MyBatis-Plus 映射约定

- 包结构：`entity / mapper / infra.typehandler / infra.persistence(MetaObjectHandler 填 created_at/updated_at)`；XML 放 `resources/mapper/`。
- `id-type: auto`（全局），`@TableField(fill = INSERT/INSERT_UPDATE)` 管时间戳。
- 分页：用到列表分页时再引 `com.baomidou:mybatis-plus-jsqlparser`（3.5.9 起分页插件拆出），**现在不加**。
- `BYTEA` ↔ `byte[]`、`JSONB` ↔ 对象用 Jackson TypeHandler（MP 自带 `JacksonTypeHandler` 标注 `@TableField(typeHandler=...)`，实体需 `autoResultMap = true`）。

## 10. 待决策

1. 聊天记录搜索是否接受"仅端侧（最近 20 轮）"？要服务端全史搜索需重新评估加密方案。
2. 图片原文件保留位置：服务器磁盘目录（含在备份内）vs 对象存储（另计费）——倾向 MVP 磁盘 + 500KB 压缩上限。
3. `model_call_log` 全量保留 180 天 vs 采样——先全量，量到再说。
4. 注销（GDPR 式）删除链路：级联删 message/memory/care + 对象存储图片，需要一条软删→30 天硬删的定时任务规格。
