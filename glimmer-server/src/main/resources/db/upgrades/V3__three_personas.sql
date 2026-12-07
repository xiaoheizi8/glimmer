-- V3: 三人格体系（listener/analyst/healer），guwen 归档
-- 顺序敏感：先摘掉 guwen 的 is_default（uq_persona_default 部分唯一索引），再插新默认。
-- 幂等可重放。

UPDATE persona SET is_default = false, status = 'archived' WHERE code = 'guwen';

INSERT INTO persona (code, name, tagline, status, is_default, sort) VALUES
    ('listener', '温暖倾听者', '随时都在，你慢慢说',   'official', true,  1),
    ('analyst',  '理性分析师', '一起把乱麻拆开',       'official', false, 2),
    ('healer',   '治愈者',     '伤口会被照顾好',       'official', false, 3)
ON CONFLICT (code) DO NOTHING;

-- 存量数据迁移：guwen 会话/用户偏好归入倾听者（风格最接近）
UPDATE conversation SET persona_code = 'listener' WHERE persona_code = 'guwen';
ALTER TABLE conversation ALTER COLUMN persona_code SET DEFAULT 'listener';

-- app_user.persona_code 是 schema.sql 后加列：老库没有，ADD COLUMN 补齐（新库 no-op）
ALTER TABLE app_user ADD COLUMN IF NOT EXISTS persona_code VARCHAR(32) NOT NULL DEFAULT 'listener';
UPDATE app_user SET persona_code = 'listener' WHERE persona_code = 'guwen';
