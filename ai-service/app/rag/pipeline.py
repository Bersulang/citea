"""问答流程：rewrite → retrieve → gate → generate → citation（技术方案 9.2 节）。

每一步是一个独立函数，与 LangGraph 的节点一一对应，后续可平滑迁移为 StateGraph。
run() 产出事件流 meta → reasoning × M → token × N → done，供 SSE 接口和评测脚本共用。
"""
from __future__ import annotations

import time
from collections.abc import AsyncIterator
from typing import Literal

from langchain_core.documents import Document
from langchain_core.messages import AIMessage, BaseMessage, HumanMessage
from langchain_core.output_parsers import StrOutputParser
from pydantic import BaseModel, Field

from app.config import get_settings
from app.models import EmbeddingOverride, LlmOverride, resolve_llm
from app.rag.citation import parse_citations
from app.rag.prompts import ANSWER_PROMPT, DIRECT_PROMPT, NO_EVIDENCE_ANSWER, REWRITE_PROMPT
from app.ingest.service import check_kb_embedding
from app.retrieval import build_retriever


class HistoryMessage(BaseModel):
    role: Literal["user", "assistant"]
    content: str


class ChatRequest(BaseModel):
    kb_id: int
    question: str = Field(min_length=1, max_length=2000)
    history: list[HistoryMessage] = []
    mode: Literal["vector", "bm25", "none"] = "vector"
    top_k: int | None = None
    threshold: float | None = None
    temperature: float | None = None
    llm: LlmOverride | None = None
    embedding: EmbeddingOverride | None = None
    thinking_effort: Literal["off", "on", "low", "medium", "high"] | None = None


class ThinkTagSplitter:
    """兼容将思考内容包在 <think>...</think> 标签内输出的模型（如部分 Ollama / 自托管模型）。"""

    OPEN = "<think>"
    CLOSE = "</think>"

    def __init__(self) -> None:
        self.in_think = False
        self.buf = ""

    def feed(self, text: str) -> list[tuple[str, str]]:
        """返回 [(kind, chunk), ...]，kind 为 'reasoning' 或 'token'。"""
        self.buf += text
        out: list[tuple[str, str]] = []
        while self.buf:
            tag = self.CLOSE if self.in_think else self.OPEN
            idx = self.buf.find(tag)
            if idx != -1:
                if idx > 0:
                    out.append(("reasoning" if self.in_think else "token", self.buf[:idx]))
                self.buf = self.buf[idx + len(tag):]
                self.in_think = not self.in_think
                continue
            # 保留可能是半截标签的尾部
            keep = 0
            for k in range(1, min(len(tag), len(self.buf)) + 1):
                if tag.startswith(self.buf[-k:]):
                    keep = k
            emit = self.buf[:-keep] if keep else self.buf
            if emit:
                out.append(("reasoning" if self.in_think else "token", emit))
                self.buf = self.buf[len(emit):]
            break
        return out

    def flush(self) -> list[tuple[str, str]]:
        if not self.buf:
            return []
        rest = self.buf
        self.buf = ""
        return [("reasoning" if self.in_think else "token", rest)]


def to_messages(history: list[HistoryMessage], turns: int) -> list[BaseMessage]:
    recent = history[-turns * 2:] if turns > 0 else []
    return [HumanMessage(m.content) if m.role == "user" else AIMessage(m.content) for m in recent]


# ---------- 各步骤 ----------

async def rewrite(question: str, history: list[HistoryMessage], llm: LlmOverride | None = None) -> str:
    """有历史时把追问改写成独立问题；没有历史直接返回原问题。改写阶段不启用深度思考以降低延迟。"""
    s = get_settings()
    if not history:
        return question
    chain = REWRITE_PROMPT | resolve_llm(llm).bind(temperature=0) | StrOutputParser()
    text = (await chain.ainvoke({"history": to_messages(history, s.rewrite_history_turns),
                                 "question": question})).strip()
    return text.splitlines()[0].strip() if text else question


async def retrieve(kb_id: int, query: str, mode: str, k: int,
                   embedding: EmbeddingOverride | None = None) -> list[Document]:
    return await build_retriever(mode, kb_id, k, embedding=embedding).ainvoke(query)


def gate(docs: list[Document], mode: str, threshold: float) -> bool:
    """低相关度拦截：仅对向量检索使用相似度阈值；BM25 分数不可比，交给提示词约束。"""
    if mode == "none":
        return True
    if not docs:
        return False
    if mode == "vector":
        return max(d.metadata["score"] for d in docs) >= threshold
    return True


def build_context(docs: list[Document]) -> str:
    parts = []
    for i, d in enumerate(docs, 1):
        m = d.metadata
        parts.append(f"[{i}] 《{m['doc_name']}》第 {m['chunk_index'] + 1} 块\n{d.page_content}")
    return "\n\n".join(parts)


def source_info(docs: list[Document]) -> list[dict]:
    return [{
        "ref_no": i,
        "chunk_id": d.metadata["chunk_id"],
        "doc_id": d.metadata["doc_id"],
        "doc_name": d.metadata["doc_name"],
        "chunk_index": d.metadata["chunk_index"],
        "heading_path": d.metadata["heading_path"],
        "score": d.metadata["score"],
        "snippet": d.page_content[:300],
    } for i, d in enumerate(docs, 1)]


# ---------- 完整流程 ----------

async def run(req: ChatRequest) -> AsyncIterator[dict]:
    """产出 {"event": ..., "data": {...}}。异常由调用方转为 error 事件。"""
    s = get_settings()
    started = time.perf_counter()
    k = req.top_k or s.retrieval_top_k
    threshold = s.score_threshold if req.threshold is None else req.threshold

    if req.mode == "vector":
        # 问题向量必须与知识库索引来自同一个嵌入模型，否则相似度没有意义
        await check_kb_embedding(req.kb_id, req.embedding)
    query = await rewrite(req.question, req.history, req.llm)
    docs = await retrieve(req.kb_id, query, req.mode, k, req.embedding)
    yield {"event": "meta", "data": {"rewritten_query": query if query != req.question else None,
                                     "mode": req.mode, "sources": source_info(docs)}}

    if not gate(docs, req.mode, threshold):
        yield {"event": "token", "data": {"text": NO_EVIDENCE_ANSWER}}
        yield {"event": "done", "data": {
            "status": "NO_EVIDENCE", "citations": [], "model": None, "usage": None,
            "latency_ms": _ms(started), "ttft_ms": _ms(started), "reasoning_ms": None}}
        return

    history = to_messages(req.history, s.answer_history_turns)
    if req.mode == "none":
        prompt = DIRECT_PROMPT.format_messages(history=history, question=req.question)
    else:
        prompt = ANSWER_PROMPT.format_messages(history=history, context=build_context(docs), question=query)

    base = resolve_llm(req.llm, thinking_effort=req.thinking_effort)
    llm = base if req.temperature is None else base.bind(temperature=req.temperature)
    answer, ttft, usage, model = [], None, None, None
    reasoning_started: float | None = None
    reasoning_ms: int | None = None
    splitter = ThinkTagSplitter()

    async for chunk in llm.astream(prompt):
        r_piece = chunk.additional_kwargs.get("reasoning_content") if chunk.additional_kwargs else None
        if r_piece:
            if reasoning_started is None:
                reasoning_started = time.perf_counter()
            yield {"event": "reasoning", "data": {"text": r_piece}}

        if chunk.content:
            raw_content = chunk.content if isinstance(chunk.content, str) else ""
            if raw_content:
                for kind, piece in splitter.feed(raw_content):
                    if kind == "reasoning":
                        if reasoning_started is None:
                            reasoning_started = time.perf_counter()
                        yield {"event": "reasoning", "data": {"text": piece}}
                    else:
                        if reasoning_started is not None and reasoning_ms is None:
                            reasoning_ms = _ms(reasoning_started)
                        if ttft is None:
                            ttft = _ms(started)
                        answer.append(piece)
                        yield {"event": "token", "data": {"text": piece}}
        if chunk.usage_metadata:
            usage = {"prompt_tokens": chunk.usage_metadata.get("input_tokens"),
                     "completion_tokens": chunk.usage_metadata.get("output_tokens")}
        model = chunk.response_metadata.get("model_name") or model

    for kind, piece in splitter.flush():
        if kind == "reasoning":
            yield {"event": "reasoning", "data": {"text": piece}}
        else:
            if reasoning_started is not None and reasoning_ms is None:
                reasoning_ms = _ms(reasoning_started)
            if ttft is None:
                ttft = _ms(started)
            answer.append(piece)
            yield {"event": "token", "data": {"text": piece}}

    if reasoning_started is not None and reasoning_ms is None:
        reasoning_ms = _ms(reasoning_started)

    text = "".join(answer)
    yield {"event": "done", "data": {
        "status": "DONE",
        "citations": parse_citations(text, len(docs)) if req.mode != "none" else [],
        "model": model or (req.llm.model if req.llm else s.llm_model),
        "usage": usage,
        "latency_ms": _ms(started),
        "ttft_ms": ttft,
        "reasoning_ms": reasoning_ms,
    }}


def _ms(started: float) -> int:
    return int((time.perf_counter() - started) * 1000)
