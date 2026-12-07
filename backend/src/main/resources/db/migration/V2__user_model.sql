-- 用户自定义的对话模型（任意 OpenAI 兼容接口）。
-- API Key 用 AES-GCM 加密后保存，密钥来自 .env 的 MODEL_SECRET；只保存末 4 位明文用于界面上识别。
CREATE TABLE user_model (
    id           BIGSERIAL PRIMARY KEY,
    user_id      BIGINT       NOT NULL REFERENCES sys_user(id) ON DELETE CASCADE,
    name         VARCHAR(50)  NOT NULL,
    base_url     VARCHAR(500) NOT NULL,
    model        VARCHAR(100) NOT NULL,
    api_key_enc  TEXT         NOT NULL,
    api_key_tail VARCHAR(8)   NOT NULL,
    extra_body   TEXT,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE (user_id, name)
);
CREATE INDEX idx_user_model_user ON user_model(user_id);
COMMENT ON COLUMN user_model.extra_body IS '服务商专有的请求参数（JSON 对象），例如关闭思考模式';
