-- V6：记忆关键词密文化（LLM 提炼的人名/宠物名等实体词不再明文落库）
ALTER TABLE memory_item ADD COLUMN IF NOT EXISTS keywords_enc BYTEA;
