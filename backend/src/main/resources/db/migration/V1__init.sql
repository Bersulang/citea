-- 个人知识库问答系统 · 初始化脚本（Flyway 自动执行）
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE sys_user (
    id            BIGSERIAL PRIMARY KEY,
    username      VARCHAR(50)  NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    nickname      VARCHAR(50),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE knowledge_base (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT       NOT NULL REFERENCES sys_user(id),
    name            VARCHAR(100) NOT NULL,
    description     VARCHAR(500),
    embedding_model VARCHAR(64)  NOT NULL,
    embedding_dim   INT          NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_kb_user ON knowledge_base(user_id);

CREATE TABLE document (
    id           BIGSERIAL PRIMARY KEY,
    kb_id        BIGINT       NOT NULL REFERENCES knowledge_base(id) ON DELETE CASCADE,
    user_id      BIGINT       NOT NULL,
    file_name    VARCHAR(255) NOT NULL,
    file_type    VARCHAR(10)  NOT NULL,
    file_size    BIGINT       NOT NULL,
    storage_path VARCHAR(500) NOT NULL,
    sha256       CHAR(64)     NOT NULL,
    status       VARCHAR(16)  NOT NULL,
    error_msg    VARCHAR(1000),
    char_count   INT,
    chunk_count  INT,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE (kb_id, sha256)
);
COMMENT ON COLUMN document.status IS 'PENDING / PROCESSING / READY / FAILED，只由 Java 修改';

-- 由 AI 服务写入；文档删除时级联删除
CREATE TABLE doc_chunk (
    id           BIGSERIAL PRIMARY KEY,
    doc_id       BIGINT  NOT NULL REFERENCES document(id) ON DELETE CASCADE,
    kb_id        BIGINT  NOT NULL,
    chunk_index  INT     NOT NULL,
    heading_path VARCHAR(500),
    source_type  VARCHAR(10) NOT NULL,
    start_block  INT     NOT NULL,
    end_block    INT     NOT NULL,
    content      TEXT    NOT NULL,
    char_count   INT     NOT NULL,
    -- 不限定维度：维度由知识库建库时的嵌入模型决定（knowledge_base.embedding_dim），更换模型后重建索引即可
    embedding    vector,
    UNIQUE (doc_id, chunk_index)
);
CREATE INDEX idx_chunk_kb ON doc_chunk(kb_id);

CREATE TABLE chat_session (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT      NOT NULL REFERENCES sys_user(id),
    kb_id      BIGINT      NOT NULL REFERENCES knowledge_base(id) ON DELETE CASCADE,
    title      VARCHAR(100),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_session_kb ON chat_session(kb_id);

CREATE TABLE chat_message (
    id                BIGSERIAL PRIMARY KEY,
    session_id        BIGINT      NOT NULL REFERENCES chat_session(id) ON DELETE CASCADE,
    role              VARCHAR(10) NOT NULL,
    content           TEXT        NOT NULL,
    rewritten_query   TEXT,
    retrieval_mode    VARCHAR(10),
    status            VARCHAR(16) NOT NULL,
    model_version     VARCHAR(64),
    latency_ms        INT,
    ttft_ms           INT,
    prompt_tokens     INT,
    completion_tokens INT,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_message_session ON chat_message(session_id);
COMMENT ON COLUMN chat_message.status IS 'GENERATING / DONE / NO_EVIDENCE / STOPPED / FAILED';

CREATE TABLE message_citation (
    id          BIGSERIAL PRIMARY KEY,
    message_id  BIGINT       NOT NULL REFERENCES chat_message(id) ON DELETE CASCADE,
    chunk_id    BIGINT       REFERENCES doc_chunk(id) ON DELETE SET NULL,
    ref_no      INT          NOT NULL,
    doc_name    VARCHAR(255) NOT NULL,
    chunk_index INT          NOT NULL,
    score       REAL
);
CREATE INDEX idx_citation_message ON message_citation(message_id);
