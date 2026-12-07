"""Python AI 服务入口。只供 Java 工程层在内网调用（技术方案 8.2 节）。

启动：uv run python -m app（端口见 .env 的 AI_SERVICE_PORT）
"""
import asyncio
import json
import logging
import secrets
import time
from contextlib import asynccontextmanager

import jieba
import openai
import psycopg.errors
from fastapi import Depends, FastAPI, Header, HTTPException, Request
from langchain_core.messages import HumanMessage
from pydantic import BaseModel
from sse_starlette import EventSourceResponse

from app import db
from app.config import get_settings
from app.ingest.service import IngestError, IngestRequest, IngestResponse, ingest
from app.models import (
    EmbeddingOverride,
    LlmOverride,
    ModelNotConfigured,
    filter_chat_models,
    filter_embedding_models,
    resolve_embeddings,
    resolve_llm,
)
from app.rag.pipeline import ChatRequest, run

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s [%(name)s] %(message)s")
log = logging.getLogger("kbqa.ai")


@asynccontextmanager
async def lifespan(_: FastAPI):
    await db.open_pool()
    await asyncio.to_thread(jieba.initialize)
    yield
    await db.close_pool()


app = FastAPI(title="citea-ai", lifespan=lifespan, docs_url="/internal/docs", openapi_url="/internal/openapi.json")


def verify_token(x_internal_token: str = Header(default="")) -> None:
    expected = get_settings().internal_token
    if not expected or not secrets.compare_digest(x_internal_token, expected):
        raise HTTPException(status_code=401, detail="内部令牌无效")


@app.middleware("http")
async def log_request(request: Request, call_next):
    rid = request.headers.get("x-request-id", "-")
    response = await call_next(request)
    log.info("%s %s %s rid=%s", request.method, request.url.path, response.status_code, rid)
    return response


def friendly_error(e: Exception) -> tuple[int, str]:
    """把外部接口和数据库异常翻译成用户能看懂的提示。"""
    if isinstance(e, ModelNotConfigured):
        return 503, str(e)
    if isinstance(e, IngestError):
        return e.status, str(e)
    if isinstance(e, openai.AuthenticationError):
        return 502, "模型服务的 API Key 无效，请检查模型配置"
    if isinstance(e, openai.NotFoundError):
        return 502, "模型服务找不到该模型或接口地址有误，请检查模型名称和接口地址"
    if isinstance(e, openai.RateLimitError):
        return 429, "模型服务限流或余额不足，请稍后重试"
    if isinstance(e, openai.APITimeoutError):
        return 504, "模型服务响应超时，请稍后重试"
    if isinstance(e, openai.APIConnectionError):
        return 502, "无法连接模型服务，请检查网络"
    if isinstance(e, openai.APIStatusError):
        return 502, f"模型服务返回错误（HTTP {e.status_code}）"
    if isinstance(e, psycopg.errors.ForeignKeyViolation):
        return 409, "文档已被删除"
    log.exception("未处理的异常")
    return 500, "AI 服务内部错误"


@app.get("/internal/health")
async def health():
    return {"status": "ok", "service": "citea-ai"}


@app.post("/internal/ingest", response_model=IngestResponse, dependencies=[Depends(verify_token)])
async def ingest_endpoint(req: IngestRequest):
    try:
        resp = await ingest(req)
        log.info("doc=%s 入库 %s 个分块", req.doc_id, resp.chunk_count)
        return resp
    except Exception as e:
        status, msg = friendly_error(e)
        raise HTTPException(status_code=status, detail=msg) from e


class LlmTestRequest(BaseModel):
    llm: LlmOverride


class LlmDiscoverRequest(BaseModel):
    base_url: str
    api_key: str
    kind: str = "chat"


class EmbeddingTestRequest(BaseModel):
    embedding: EmbeddingOverride


@app.post("/internal/llm/models", dependencies=[Depends(verify_token)])
async def llm_discover_endpoint(req: LlmDiscoverRequest):
    """通过 OpenAI 兼容的 GET /models 接口拉取该 API Key 下可用的模型列表（chat / embedding）。"""
    client = openai.AsyncOpenAI(
        api_key=req.api_key,
        base_url=req.base_url.rstrip("/"),
        timeout=15.0,
        max_retries=1,
    )
    try:
        page = await client.models.list()
        ids = [m.id for m in page.data if getattr(m, "id", None)]
    except openai.NotFoundError as e:
        raise HTTPException(status_code=404, detail="该服务商接口不支持自动获取模型列表，请手动输入模型名称") from e
    except Exception as e:
        status, detail = friendly_error(e)
        raise HTTPException(status_code=status, detail=detail) from e
    finally:
        await client.close()
    filtered = filter_embedding_models(ids) if req.kind == "embedding" else filter_chat_models(ids)
    return {"models": filtered}


@app.post("/internal/embedding/test", dependencies=[Depends(verify_token)])
async def embedding_test_endpoint(req: EmbeddingTestRequest):
    """测试向量模型连通性，并返回实际向量维度。"""
    started = time.perf_counter()
    try:
        vec = await resolve_embeddings(req.embedding).aembed_query("连接测试")
    except Exception as e:
        status, detail = friendly_error(e)
        raise HTTPException(status_code=status, detail=detail) from e
    return {
        "model": req.embedding.model,
        "dimension": len(vec),
        "latency_ms": int((time.perf_counter() - started) * 1000),
    }


@app.post("/internal/llm/test", dependencies=[Depends(verify_token)])
async def llm_test_endpoint(req: LlmTestRequest):
    """测试自定义模型：发一条很短的消息，确认接口地址、Key 和模型名称可用。"""
    started = time.perf_counter()
    try:
        msg = await resolve_llm(req.llm).bind(max_tokens=16, temperature=0).ainvoke(
            [HumanMessage("请只回复“连接成功”四个字。")])
    except Exception as e:
        status, detail = friendly_error(e)
        raise HTTPException(status_code=status, detail=detail) from e
    reply = msg.content if isinstance(msg.content, str) else str(msg.content)
    return {
        "model": msg.response_metadata.get("model_name") or req.llm.model,
        "latency_ms": int((time.perf_counter() - started) * 1000),
        "reply": reply.strip()[:60],
    }


@app.post("/internal/chat", dependencies=[Depends(verify_token)])
async def chat_endpoint(req: ChatRequest):
    async def events():
        try:
            async for ev in run(req):
                yield {"event": ev["event"], "data": json.dumps(ev["data"], ensure_ascii=False)}
        except asyncio.CancelledError:
            # 客户端断开（用户停止生成）：直接结束，不再向模型拉流
            log.info("chat cancelled kb=%s", req.kb_id)
            raise
        except Exception as e:
            _, msg = friendly_error(e)
            yield {"event": "error", "data": json.dumps({"message": msg}, ensure_ascii=False)}

    # 定期发送心跳注释，防止连接在检索或改写阶段被中间设备断开
    return EventSourceResponse(events(), ping=get_settings().sse_ping_seconds, headers={"X-Accel-Buffering": "no"})
