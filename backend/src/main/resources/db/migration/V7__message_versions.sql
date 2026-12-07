-- 回答多版本支持：每条 ASSISTANT 回答关联所属的 USER 提问（parent_id），并通过 is_active 标记当前选中的回答版本

ALTER TABLE chat_message
    ADD COLUMN IF NOT EXISTS parent_id BIGINT REFERENCES chat_message(id) ON DELETE CASCADE,
    ADD COLUMN IF NOT EXISTS is_active BOOLEAN NOT NULL DEFAULT TRUE;

CREATE INDEX IF NOT EXISTS idx_message_session_parent ON chat_message (session_id, parent_id, id);

-- 为已有历史回答回填其对应的上一条用户提问
UPDATE chat_message a
SET parent_id = (
    SELECT u.id
    FROM chat_message u
    WHERE u.session_id = a.session_id
      AND u.role = 'USER'
      AND u.id < a.id
    ORDER BY u.id DESC
    LIMIT 1
)
WHERE a.role = 'ASSISTANT'
  AND a.parent_id IS NULL;
