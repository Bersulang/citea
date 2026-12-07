from langchain_core.callbacks import AsyncCallbackManagerForRetrieverRun, CallbackManagerForRetrieverRun
from langchain_core.documents import Document
from langchain_core.retrievers import BaseRetriever

from app.models import EmbeddingOverride
from app.retrieval.bm25 import Bm25ChunkRetriever
from app.retrieval.vector import PgVectorRetriever


class NoRetriever(BaseRetriever):
    """直接问答对照组：不检索任何资料。"""

    def _get_relevant_documents(self, query: str, *, run_manager: CallbackManagerForRetrieverRun) -> list[Document]:
        return []

    async def _aget_relevant_documents(self, query: str, *,
                                       run_manager: AsyncCallbackManagerForRetrieverRun) -> list[Document]:
        return []


def build_retriever(mode: str, kb_id: int, k: int, embedding: EmbeddingOverride | None = None) -> BaseRetriever:
    if mode == "vector":
        return PgVectorRetriever(kb_id=kb_id, k=k, embedding=embedding)
    if mode == "bm25":
        return Bm25ChunkRetriever(kb_id=kb_id, k=k)
    if mode == "none":
        return NoRetriever()
    raise ValueError(f"未知的检索方式：{mode}")
