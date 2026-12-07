-- 记录用户是否已从环境配置初始化过默认对话模型，避免删除后被重复写入
ALTER TABLE sys_user
    ADD COLUMN IF NOT EXISTS default_model_seeded BOOLEAN NOT NULL DEFAULT FALSE;
