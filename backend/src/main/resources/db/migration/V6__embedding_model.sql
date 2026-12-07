-- 用户自定义的向量（嵌入）模型配置：支持通过界面管理多个向量模型，并指定当前启用的模型
CREATE TABLE IF NOT EXISTS user_embedding_model (
    id           BIGSERIAL    PRIMARY KEY,
    user_id      BIGINT       NOT NULL REFERENCES sys_user(id) ON DELETE CASCADE,
    name         VARCHAR(50)  NOT NULL,
    base_url     VARCHAR(500) NOT NULL,
    model        VARCHAR(100) NOT NULL,
    dimension    INT          NOT NULL,
    api_key_enc  TEXT         NOT NULL,
    api_key_tail VARCHAR(8)   NOT NULL,
    is_active    BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE (user_id, name)
);
CREATE INDEX IF NOT EXISTS idx_user_embedding_user ON user_embedding_model(user_id);
