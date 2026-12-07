-- 一个已保存的 API Key 配置下可启用多个对话模型（JSON 字符串数组）
ALTER TABLE user_model
    ADD COLUMN IF NOT EXISTS enabled_models TEXT;

COMMENT ON COLUMN user_model.enabled_models IS '该密钥下已启用的模型 ID 列表（JSON 数组）';
