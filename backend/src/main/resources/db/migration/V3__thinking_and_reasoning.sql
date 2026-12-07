-- 模型思考能力配置、消息思考过程持久化，以及全量会话查询索引
ALTER TABLE user_model
    ADD COLUMN IF NOT EXISTS thinking_mode VARCHAR(16) NOT NULL DEFAULT 'auto';

COMMENT ON COLUMN user_model.thinking_mode IS 'auto / none / toggle / levels';

ALTER TABLE chat_message
    ADD COLUMN IF NOT EXISTS reasoning TEXT,
    ADD COLUMN IF NOT EXISTS reasoning_ms INT;

CREATE INDEX IF NOT EXISTS idx_session_user_updated ON chat_session(user_id, updated_at DESC);
