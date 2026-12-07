"""语义检索：pgvector 余弦距离，精确检索（结果确定，便于实验复现）。"""
import numpy as np
from langchain_core.callbacks import AsyncCallbackManagerForRetrieverRun, CallbackManagerForRetrieverRun
from langchain_core.documents import Document
from langchain_core.retrievers import BaseRetriever

from app.db import pool
from app.models import EmbeddingOverride, resolve_embeddings
from app.retrieval.base import CHUNK_COLUMNS, READY_FILTER, to_document


class PgVectorRetriever(BaseRetriever):
    kb_id: int
    k: int = 5
    embedding: EmbeddingOverride | None = None

    def _get_relevant_documents(self, query: str, *, run_manager: CallbackManagerForRetrieverRun) -> list[Document]:
        raise NotImplementedError("请使用异步接口 ainvoke")

    async def _aget_relevant_documents(self, query: str, *,
                                       run_manager: AsyncCallbackManagerForRetrieverRun) -> list[Document]:
        vec = np.asarray(await resolve_embeddings(self.embedding).aembed_query(query), dtype=np.float32)
        async with pool().connection() as conn:
            cur = await conn.execute(
                f"""SELECT {CHUNK_COLUMNS}, 1 - (c.embedding <=> %s) AS score
                    FROM doc_chunk c JOIN document d ON d.id = c.doc_id
                    WHERE {READY_FILTER}
                    ORDER BY c.embedding <=> %s
                    LIMIT %s""",
                (vec, self.kb_id, vec, self.k),
            )
            rows = await cur.fetchall()
        return [to_document(r, r["score"]) for r in rows]
