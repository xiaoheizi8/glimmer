-- V3：自定义人格（UGC persona）。手动执行：见 README「数据库变更」
-- persona 表预留的 status='ugc' 正式启用，加归属列
ALTER TABLE persona ADD COLUMN IF NOT EXISTS user_id BIGINT;
CREATE INDEX IF NOT EXISTS ix_persona_user ON persona (user_id) WHERE user_id IS NOT NULL;
