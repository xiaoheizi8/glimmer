-- ============================================================
-- 微光 glimmer-server · 数据库结构（PostgreSQL 16 + pgvector）
-- 目标库：独立数据库 glimmer（表在其 public schema，无库内前缀）
-- 约定：全脚本幂等（IF NOT EXISTS / ON CONFLICT），dev 由 spring.sql.init 自动执行
-- 升级：改动另建 db/upgrades/V{n}__描述.sql，生产手动执行，见 weiguang-db-design.md §8
-- ============================================================

-- 向量扩展（yzfy 为 glimmer 库属主可执行；失败时超管跑一次即可，不影响建表幂等）
CREATE EXTENSION IF NOT EXISTS vector;

-- ---------- 1. 用户与设置（登录=邮箱验证码注册/密码） ----------
CREATE TABLE IF NOT EXISTS app_user (
    id             BIGSERIAL PRIMARY KEY,
    email          VARCHAR(128) UNIQUE,                   -- 登录主账号
    password_hash  VARCHAR(100),                          -- BCrypt
    device_id      VARCHAR(64) UNIQUE,                    -- 旧设备直登兼容，可空
    nickname       VARCHAR(64),
    status         SMALLINT     NOT NULL DEFAULT 0,       -- 0 正常 / 1 注销
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    last_active_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS user_setting (
    user_id              BIGINT PRIMARY KEY REFERENCES app_user (id),
    persona_code         VARCHAR(32) NOT NULL DEFAULT 'listener',
    push_token           TEXT,                            -- 厂商推送 token
    push_channel         VARCHAR(16),                     -- huawei/xiaomi/oppo/vivo/honor
    care_enabled         BOOLEAN     NOT NULL DEFAULT true,
    quiet_start          TIME        NOT NULL DEFAULT '22:30',
    quiet_end            TIME        NOT NULL DEFAULT '08:00',
    max_care_per_day     SMALLINT    NOT NULL DEFAULT 2,
    consecutive_ignored  INT         NOT NULL DEFAULT 0,  -- 关怀退避计数（§3.3 用户级退避）
    care_cooldown_until  TIMESTAMPTZ,
    prefs                JSONB       NOT NULL DEFAULT '{}', -- 语速/音高/未来开关位，免升表
    updated_at           TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ---------- 2. 角色（P0 历史单行人设，P1 三人格：知晚/予澈/雨停） ----------
CREATE TABLE IF NOT EXISTS persona (
    code       VARCHAR(32) PRIMARY KEY,
    name       VARCHAR(64) NOT NULL,
    tagline    VARCHAR(128),
    avatar_key VARCHAR(128),                              -- 服务器对象路径/静态资源键
    prompt_enc BYTEA,                                     -- 人设 system prompt 属核心 IP，密文存储
    voice      JSONB,                                     -- 音色/语速/语气参数
    welcome    JSONB,                                     -- 欢迎语数组
    status     VARCHAR(16) NOT NULL DEFAULT 'official',   -- official / draft / ugc
    is_default BOOLEAN     NOT NULL DEFAULT false,
    sort       INT         NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_persona_default ON persona (is_default) WHERE is_default;

-- 三个人格（用户选择面，均有真名：知晚/予澈/雨停）；guwen 为历史单一人设，归档保留行（旧会话 prompt 回落可读）
INSERT INTO persona (code, name, tagline, status, is_default, sort) VALUES
    ('listener', '知晚', '随时都在，你慢慢说', 'official', true, 1),
    ('analyst', '予澈', '一起把乱麻拆开', 'official', false, 2),
    ('healer', '雨停', '伤口会被照顾好', 'official', false, 3),
    ('guwen', '微光·旧版', NULL, 'archived', false, 99)
ON CONFLICT (code) DO NOTHING;

-- ---------- 3. 会话与消息 ----------
CREATE TABLE IF NOT EXISTS conversation (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT      NOT NULL REFERENCES app_user (id),
    persona_code    VARCHAR(32) NOT NULL DEFAULT 'listener',
    channel         VARCHAR(16) NOT NULL DEFAULT 'chat',  -- chat / voice
    title           VARCHAR(128),
    message_count   INT         NOT NULL DEFAULT 0,       -- 反范式计数（列表页/统计免 COUNT）
    last_message_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_conversation_user ON conversation (user_id, last_message_at DESC);

-- 正文密文（AES-256-GCM: iv||ciphertext||tag 打包）；Room 同步游标 = 全局递增 id
CREATE TABLE IF NOT EXISTS message (
    id              BIGSERIAL PRIMARY KEY,
    conversation_id BIGINT      NOT NULL REFERENCES conversation (id),
    role            VARCHAR(16) NOT NULL CHECK (role IN ('user', 'assistant', 'system')),
    kind            VARCHAR(16) NOT NULL DEFAULT 'text',  -- text/image/voice/care（care=主动关怀，算打扰账）
    content_enc     BYTEA       NOT NULL,
    content_meta    JSONB       NOT NULL DEFAULT '{}',    -- 明文元数据：model/token/图片尺寸/语音时长/ASR置信度
    client_msg_id   VARCHAR(40),                          -- 弱网重传幂等键
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX        IF NOT EXISTS idx_message_conv  ON message (conversation_id, id DESC);
CREATE UNIQUE INDEX IF NOT EXISTS uq_message_client ON message (conversation_id, client_msg_id) WHERE client_msg_id IS NOT NULL;

-- ---------- 4. 长期记忆（情节 + 多模态档案，选型文档 §3.4） ----------
CREATE TABLE IF NOT EXISTS memory_item (
    id                BIGSERIAL PRIMARY KEY,
    user_id           BIGINT      NOT NULL REFERENCES app_user (id),
    modality          VARCHAR(16) NOT NULL DEFAULT 'text',   -- text / image
    summary_enc       BYTEA       NOT NULL,                  -- 记忆正文密文
    keywords          TEXT[]      NOT NULL DEFAULT '{}',     -- 旧版明文数组（已废弃，重加密后清空）
    keywords_enc      BYTEA,                                 -- 关键词密文：LLM 提炼的人名/宠物名属个人事实
    tags              TEXT[]      NOT NULL DEFAULT '{}',     -- 分类标签（人宠/作息/约定/喜好）——固定枚举，无个人信息
    content_hash      CHAR(64),                              -- 明文摘要 sha256，写入去重
    source_message_id BIGINT,
    attachment_key    VARCHAR(256),                          -- modality=image 时原图对象路径
    embedding         vector(1024),                          -- 维度= glimmer.memory.embedding-dim
    heat              NUMERIC(6,4) NOT NULL DEFAULT 1.0,     -- 时间衰减分（定时任务乘 decay_daily）
    pinned            BOOLEAN      NOT NULL DEFAULT false,   -- 用户置顶的“关于人格/关于我”条目
    last_used_at      TIMESTAMPTZ,                           -- 最近被召回命中：衰减豁免 + recency 依据
    occurred_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_memory_user      ON memory_item (user_id, heat DESC);
CREATE INDEX IF NOT EXISTS idx_memory_keywords  ON memory_item USING GIN (keywords);
CREATE INDEX IF NOT EXISTS idx_memory_tags      ON memory_item USING GIN (tags);
-- 2C4G 保守参数；百万向量前不换库（选型文档 §4 向量库行）
CREATE INDEX IF NOT EXISTS idx_memory_embedding ON memory_item USING hnsw (embedding vector_cosine_ops) WITH (m = 16, ef_construction = 64);

-- ---------- 5. 异步任务：记忆写入 outbox / 主动关怀调度 ----------
CREATE TABLE IF NOT EXISTS memory_outbox (
    id            BIGSERIAL PRIMARY KEY,
    payload       JSONB       NOT NULL,   -- {user_id, conversation_id, message_ids[], op}
    status        VARCHAR(16) NOT NULL DEFAULT 'pending',  -- pending/done/failed
    retry_count   INT         NOT NULL DEFAULT 0,
    next_retry_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_error    TEXT,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_outbox_pending ON memory_outbox (next_retry_at) WHERE status = 'pending';

-- 主动关怀任务表：@Scheduled 扫描（选型文档 §3.3 关怀 graph 的触发层）
CREATE TABLE IF NOT EXISTS care_task (
    id           BIGSERIAL PRIMARY KEY,
    user_id      BIGINT      NOT NULL REFERENCES app_user (id),
    kind         VARCHAR(32) NOT NULL,   -- promise_reminder/quiet_greeting/topic_followup/anniversary
    trigger_ref  JSONB       NOT NULL DEFAULT '{}',  -- 例 {"memory_id":123,"promise_at":"..."}
    score        NUMERIC(5,4),           -- 触发打分结果，可追溯为什么发/不发
    due_at       TIMESTAMPTZ NOT NULL,
    status       VARCHAR(16) NOT NULL DEFAULT 'pending', -- pending/fired/skipped/cancelled/expired
    result       VARCHAR(48),            -- sent/suppressed:daily_cap/suppressed:ignored/critic_blocked:empty/graph_error（观测用）
    fired_at     TIMESTAMPTZ,
    last_error   TEXT,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_care_due  ON care_task (due_at) WHERE status = 'pending';
CREATE INDEX IF NOT EXISTS idx_care_user ON care_task (user_id, status);

-- ---------- 6. 可观测与账单（PRD「账单」页数据源） ----------
CREATE TABLE IF NOT EXISTS model_call_log (
    id                BIGSERIAL PRIMARY KEY,
    user_id           BIGINT,
    conversation_id   BIGINT,
    message_id        BIGINT,
    provider          VARCHAR(16) NOT NULL,   -- qwen / doubao
    model             VARCHAR(64) NOT NULL,
    kind              VARCHAR(16) NOT NULL,   -- chat/embedding/tts/moderation
    prompt_tokens     INT,
    completion_tokens INT,
    tts_chars         INT,
    cost_est          NUMERIC(12, 6),         -- 按选型文档 §6 单价表服务端估算
    first_token_ms    INT,                    -- 流式 SLA 埋点
    total_ms          INT,
    route_reason      VARCHAR(32),            -- chitchat/reasoning/vision/fallback
    fallback          BOOLEAN NOT NULL DEFAULT false,
    success           BOOLEAN NOT NULL DEFAULT true,
    error_code        VARCHAR(64),
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_call_ts   ON model_call_log (created_at DESC);
CREATE INDEX IF NOT EXISTS idx_call_user ON model_call_log (user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_call_kind ON model_call_log (kind, created_at);

CREATE OR REPLACE VIEW v_cost_daily AS
SELECT date_trunc('day', created_at)       AS day,
       user_id,
       provider,
       kind,
       count(*)                            AS calls,
       coalesce(sum(prompt_tokens), 0)     AS prompt_tokens,
       coalesce(sum(completion_tokens), 0) AS completion_tokens,
       coalesce(sum(tts_chars), 0)         AS tts_chars,
       coalesce(sum(cost_est), 0)          AS cost_est
FROM model_call_log
GROUP BY 1, 2, 3, 4;
