-- V2：登录方式改为邮箱注册（存量 glimmer 库执行；幂等）
ALTER TABLE app_user ALTER COLUMN device_id DROP NOT NULL;
ALTER TABLE app_user ADD COLUMN IF NOT EXISTS email VARCHAR(128);
ALTER TABLE app_user ADD COLUMN IF NOT EXISTS password_hash VARCHAR(100);
CREATE UNIQUE INDEX IF NOT EXISTS uq_user_email ON app_user (email) WHERE email IS NOT NULL;
