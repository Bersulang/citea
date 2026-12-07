"""关键词检索基线：LangChain BM25Retriever（rank-bm25 实现）+ jieba 中文分词。

索引按知识库缓存在内存中，数据库是唯一数据源：每次查询先比较该知识库可用分块的数量和最大 ID，
有变化（上传、删除、重建）就重新构建，不存在两边数据不一致的问题。
"""
import asyncio
import logging
import re

import jieba
import numpy as np
from langchain_community.retrievers import BM25Retriever
from langchain_core.callbacks import AsyncCallbackManagerForRetrieverRun, CallbackManagerForRetrieverRun
from langchain_core.documents import Document
from langchain_core.retrievers import BaseRetriever

from app.db import pool
from app.retrieval.base import CHUNK_COLUMNS, READY_FILTER, to_document

jieba.setLogLevel(logging.WARNING)

_TOKEN = re.compile(r"\w", re.UNICODE)
# 常用中文虚词和疑问词，参与匹配只会引入噪声
STOPWORDS = set(
    "的 了 是 在 和 与 及 或 也 就 都 而 被 把 对 从 到 为 以 于 之 其 这 那 这个 那个 这些 那些 "
    "什么 怎么 怎样 如何 为什么 哪些 哪个 哪里 吗 呢 吧 啊 呀 么 请 请问 一下 一个 有 有没有 "
    "可以 能 能否 是否 会 要 需要 应该 我 你 他 她 它 我们 你们 他们 它们 自己 中 上 下 里 "
    "等 等等 还 又 很 更 最 再 并 并且 但 但是 如果 因为 所以 然后 以及 通过 进行 使用 关于".split()
)
_cache: dict[int, tuple[tuple[int, int], BM25Retriever, list[dict]]] = {}
_lock = asyncio.Lock()

TOKENIZER = "jieba.lcut_for_search（小写，去除标点、空白和常用停用词）"


def tokenize(text: str) -> list[str]:
    return [t for t in jieba.lcut_for_search(text.lower()) if _TOKEN.search(t) and t not in STOPWORDS]


async def _index(kb_id: int) -> tuple[BM25Retriever, list[dict]] | None:
    async with pool().connection() as conn:
        cur = await conn.execute(
            f"""SELECT count(*) AS n, coalesce(max(c.id), 0) AS max_id
                FROM doc_chunk c JOIN document d ON d.id = c.doc_id WHERE {READY_FILTER}""", (kb_id,))
        stat = await cur.fetchone()
        fingerprint = (stat["n"], stat["max_id"])
        if fingerprint[0] == 0:
            return None
        cached = _cache.get(kb_id)
        if cached and cached[0] == fingerprint:
            return cached[1], cached[2]
        cur = await conn.execute(
            f"""SELECT {CHUNK_COLUMNS} FROM doc_chunk c JOIN document d ON d.id = c.doc_id
                WHERE {READY_FILTER} ORDER BY c.id""", (kb_id,))
        rows = await cur.fetchall()
    retriever = await asyncio.to_thread(
        BM25Retriever.from_texts, [r["content"] for r in rows], preprocess_func=tokenize)
    _cache[kb_id] = (fingerprint, retriever, rows)
    return retriever, rows


class Bm25ChunkRetriever(BaseRetriever):
    kb_id: int
    k: int = 5

    def _get_relevant_documents(self, query: str, *, run_manager: CallbackManagerForRetrieverRun) -> list[Document]:
        raise NotImplementedError("请使用异步接口 ainvoke")

    async def _aget_relevant_documents(self, query: str, *,
                                       run_manager: AsyncCallbackManagerForRetrieverRun) -> list[Document]:
        async with _lock:
            index = await _index(self.kb_id)
        if index is None:
            return []
        retriever, rows = index
        # 直接用 BM25Retriever 内部的 rank-bm25 打分，以便拿到分数写入来源信息
        bm25 = retriever.vectorizer
        tokens = tokenize(query)
        scores = bm25.get_scores(tokens)
        # 与问题没有任何共同词的分块不算命中。不用 score > 0 判断：分块很少时 IDF 可能为 0 或负数
        candidates = [i for i in np.argsort(scores)[::-1] if any(t in bm25.doc_freqs[i] for t in tokens)]
        return [to_document(rows[i], scores[i]) for i in candidates[: self.k]]
