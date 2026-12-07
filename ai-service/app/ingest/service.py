"""入库：分块 → 批量向量化 → 在一个事务里替换该文档的全部分块。"""
import numpy as np
from pydantic import BaseModel

from app.config import get_settings
from app.db import pool
from app.ingest.splitter import Block, split_blocks
from app.models import EmbeddingOverride, resolve_embeddings


class IngestRequest(BaseModel):
    doc_id: int
    kb_id: int
    blocks: list[Block]
    chunk_size: int | None = None
    chunk_overlap: int | None = None
    embedding: EmbeddingOverride | None = None


class IngestResponse(BaseModel):
    chunk_count: int
    char_count: int
    embedding_model: str


class IngestError(Exception):
    def __init__(self, status: int, message: str):
        super().__init__(message)
        self.status = status


async def check_kb_embedding(kb_id: int, embedding: EmbeddingOverride | None = None) -> None:
    """同一知识库必须使用一致的向量模型和维度，否则需重建索引。"""
    s = get_settings()
    target_model = embedding.model if embedding else s.embedding_model
    target_dim = embedding.dimensions if (embedding and embedding.dimensions) else s.embedding_dim

    async with pool().connection() as conn:
        cur = await conn.execute(
            "SELECT embedding_model, embedding_dim FROM knowledge_base WHERE id = %s", (kb_id,))
        kb = await cur.fetchone()
    if kb is None:
        raise IngestError(404, "知识库不存在")
    if kb["embedding_model"] != target_model or kb["embedding_dim"] != target_dim:
        raise IngestError(409, f"该知识库的索引使用 {kb['embedding_model']}（{kb['embedding_dim']} 维）生成，"
                               f"与当前启用的 {target_model}（{target_dim} 维）不一致，"
                               f"请在文档管理页点击“按当前模型重建全部索引”")


async def ingest(req: IngestRequest) -> IngestResponse:
    s = get_settings()
    await check_kb_embedding(req.kb_id, req.embedding)
    chunks = split_blocks(req.blocks, req.chunk_size or s.chunk_size, req.chunk_overlap or s.chunk_overlap)
    if not chunks:
        raise IngestError(422, "没有可建立索引的文字内容")

    target_model = req.embedding.model if req.embedding else s.embedding_model
    target_dim = req.embedding.dimensions if (req.embedding and req.embedding.dimensions) else s.embedding_dim

    vectors = await resolve_embeddings(req.embedding).aembed_documents([c.content for c in chunks])
    if len(vectors[0]) != target_dim:
        raise IngestError(500, f"向量维度为 {len(vectors[0])}，与配置的 {target_dim} 不一致")

    async with pool().connection() as conn, conn.transaction():
        await conn.execute("DELETE FROM doc_chunk WHERE doc_id = %s", (req.doc_id,))
        async with conn.cursor() as cur:
            await cur.executemany(
                """INSERT INTO doc_chunk (doc_id, kb_id, chunk_index, heading_path, source_type,
                                          start_block, end_block, content, char_count, embedding)
                   VALUES (%s, %s, %s, %s, %s, %s, %s, %s, %s, %s)""",
                [(req.doc_id, req.kb_id, c.index, c.heading_path[:500] or None, c.source_type,
                  c.start_block, c.end_block, c.content, c.char_count, np.asarray(v, dtype=np.float32))
                 for c, v in zip(chunks, vectors)],
            )
    return IngestResponse(
        chunk_count=len(chunks),
        char_count=sum(c.char_count for c in chunks),
        embedding_model=target_model,
    )
