-- V5：记忆使用记账（防衰减误伤热记忆）
ALTER TABLE memory_item ADD COLUMN IF NOT EXISTS last_used_at TIMESTAMPTZ;
