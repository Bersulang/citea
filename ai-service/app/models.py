"""模型工厂。对话模型和嵌入模型都通过 OpenAI 兼容接口接入，服务商、模型名称和参数全部来自 .env，
更换服务商（DeepSeek、通义千问、智谱、OpenAI 等）只需修改 .env，无需改代码。
业务代码只依赖 LangChain 的 BaseChatModel / Embeddings 抽象。"""
import copy
import json
import re
from collections import OrderedDict
from functools import lru_cache
from typing import Any

from langchain_core.embeddings import Embeddings
from langchain_core.language_models import BaseChatModel
from langchain_openai import ChatOpenAI, OpenAIEmbeddings
from pydantic import BaseModel, Field

from app.config import Settings, get_settings

_NON_CHAT_MODEL_RE = re.compile(
    r"(^|[-_/:.])("
    r"embed|embedding|rerank|bge|gte|e5|text-similarity|text-search|"
    r"tts|whisper|asr|stt|audio|speech|realtime|transcribe|cosyvoice|paraformer|"
    r"dall-e|cogview|cogvideox?|wanx|flux|imagen|veo|sora|midjourney|stable-diffusion|"
    r"moderation|omni-moderation|guard|shield|ocr|davinci|babbage|curie|ada"
    r")([-_/:.\d]|$)",
    re.IGNORECASE,
)


_EMBEDDING_MODEL_RE = re.compile(
    r"(^|[-_/:.])(embed|embedding|bge|gte|e5|text-embedding|jina-embeddings)([-_/:.\d]|$)",
    re.IGNORECASE,
)


def filter_chat_models(model_ids: list[str]) -> list[str]:
    """从服务商 GET /models 返回中过滤掉明显的嵌入、重排、语音、图像、视频与审核模型。"""
    seen: set[str] = set()
    chat: list[str] = []
    all_clean: list[str] = []
    for raw in model_ids:
        mid = (raw or "").strip()
        if not mid or mid in seen:
            continue
        seen.add(mid)
        all_clean.append(mid)
        if not _NON_CHAT_MODEL_RE.search(mid):
            chat.append(mid)
    result = chat if chat else all_clean
    return sorted(result, key=str.lower)


def filter_embedding_models(model_ids: list[str]) -> list[str]:
    """从服务商 GET /models 返回中筛选向量（嵌入）模型；若未命中关键词则返回完整列表供用户自选。"""
    seen: set[str] = set()
    emb: list[str] = []
    all_clean: list[str] = []
    for raw in model_ids:
        mid = (raw or "").strip()
        if not mid or mid in seen:
            continue
        seen.add(mid)
        all_clean.append(mid)
        if _EMBEDDING_MODEL_RE.search(mid):
            emb.append(mid)
    result = emb if emb else all_clean
    return sorted(result, key=str.lower)


class ModelNotConfigured(RuntimeError):
    pass


class ReasoningChatOpenAI(ChatOpenAI):
    """兼容 DeepSeek / GLM / Qwen / OpenAI 兼容接口流式返回的 reasoning_content / reasoning 字段。"""

    def _convert_chunk_to_generation_chunk(
        self,
        chunk: dict,
        default_chunk_class: type,
        base_generation_info: dict | None,
    ):
        gen = super()._convert_chunk_to_generation_chunk(chunk, default_chunk_class, base_generation_info)
        if gen is not None:
            choices = chunk.get("choices") or chunk.get("chunk", {}).get("choices") or []
            if choices:
                delta = choices[0].get("delta") or {}
                reasoning = delta.get("reasoning_content") or delta.get("reasoning")
                if reasoning:
                    gen.message.additional_kwargs["reasoning_content"] = reasoning
        return gen


class LlmOverride(BaseModel):
    """用户在界面上配置的对话模型（任意 OpenAI 兼容接口）。由 Java 后端解密 API Key 后随请求传入。"""
    base_url: str = Field(min_length=1, max_length=500)
    api_key: str = Field(min_length=1, max_length=500, repr=False)
    model: str = Field(min_length=1, max_length=100)
    extra_body: dict | None = None


class EmbeddingOverride(BaseModel):
    """用户在界面上配置的向量（嵌入）模型。由 Java 后端解密 API Key 后随请求传入。"""
    base_url: str = Field(min_length=1, max_length=500)
    api_key: str = Field(min_length=1, max_length=500, repr=False)
    model: str = Field(min_length=1, max_length=100)
    dimensions: int | None = None


def apply_thinking_effort(
    base_url: str,
    model: str,
    base_extra: dict[str, Any] | None,
    effort: str | None,
) -> dict[str, Any] | None:
    """将界面选择的思考强度（off/on/low/medium/high）映射为不同 OpenAI 兼容服务商的请求参数。"""
    extra: dict[str, Any] = copy.deepcopy(base_extra) if base_extra else {}
    if not effort:
        return extra or None

    url_l = (base_url or "").lower()
    model_l = (model or "").lower()

    # 1. 阿里云百炼 / Qwen3 / QwQ
    if "dashscope" in url_l or "qwen3" in model_l or "qwq" in model_l or "enable_thinking" in extra:
        extra.pop("thinking", None)
        if effort == "off":
            extra["enable_thinking"] = False
            extra.pop("thinking_budget", None)
        else:
            extra["enable_thinking"] = True
            if effort in ("low", "medium", "high"):
                extra["thinking_budget"] = {"low": 1024, "medium": 4096, "high": 12288}[effort]
        return extra or None

    # 2. DeepSeek / 智谱 GLM / 火山方舟 / 已声明 thinking 结构的接口
    if (
        "deepseek" in url_l
        or "deepseek" in model_l
        or "bigmodel" in url_l
        or "glm" in model_l
        or "volces" in url_l
        or "thinking" in extra
    ):
        extra["thinking"] = {"type": "disabled" if effort == "off" else "enabled"}
        return extra or None

    # 3. OpenAI / Gemini OpenAI 兼容 / 其他支持 reasoning_effort 的接口
    if effort == "off":
        extra.pop("reasoning_effort", None)
        if "gemini" in model_l:
            extra["reasoning_effort"] = "none"
    elif effort == "on":
        extra["reasoning_effort"] = "medium"
    else:
        extra["reasoning_effort"] = effort
    return extra or None


def build_llm(s: Settings, extra_body_override: dict[str, Any] | None = None) -> BaseChatModel:
    if not s.llm_api_key:
        raise ModelNotConfigured("请先在「设置 → 模型 → 对话模型」中配置一个对话模型")
    extra = s.llm_extra_body if extra_body_override is None else extra_body_override
    return ReasoningChatOpenAI(
        model=s.llm_model,
        base_url=s.llm_base_url,
        api_key=s.llm_api_key,
        temperature=s.llm_temperature,
        max_tokens=s.llm_max_tokens,
        timeout=s.llm_timeout_seconds,
        max_retries=s.llm_max_retries,
        stream_usage=True,
        extra_body=extra or None,
    )


def build_embeddings(s: Settings) -> Embeddings:
    if not s.embedding_api_key:
        raise ModelNotConfigured("请先在「设置 → 模型 → 向量模型」中配置一个向量模型")
    return OpenAIEmbeddings(
        model=s.embedding_model,
        base_url=s.embedding_base_url,
        api_key=s.embedding_api_key,
        dimensions=s.embedding_dim,
        chunk_size=s.embedding_batch_size,
        max_retries=s.embedding_max_retries,
        check_embedding_ctx_length=False,
        model_kwargs={"encoding_format": "float"},
    )


def build_custom_embeddings(o: EmbeddingOverride, s: Settings) -> Embeddings:
    kwargs: dict[str, Any] = {
        "model": o.model,
        "base_url": o.base_url,
        "api_key": o.api_key,
        "chunk_size": s.embedding_batch_size,
        "max_retries": s.embedding_max_retries,
        "check_embedding_ctx_length": False,
        "model_kwargs": {"encoding_format": "float"},
    }
    if o.dimensions and o.dimensions > 0:
        kwargs["dimensions"] = o.dimensions
    return OpenAIEmbeddings(**kwargs)


@lru_cache
def get_llm() -> BaseChatModel:
    return build_llm(get_settings())


def build_custom_llm(o: LlmOverride, s: Settings, extra_body_override: dict[str, Any] | None = None) -> BaseChatModel:
    """自定义模型只替换地址、Key、模型名和专有参数；温度、超时、重试等仍使用 .env 中的设置。"""
    extra = o.extra_body if extra_body_override is None else extra_body_override
    return ReasoningChatOpenAI(
        model=o.model,
        base_url=o.base_url,
        api_key=o.api_key,
        temperature=s.llm_temperature,
        max_tokens=s.llm_max_tokens,
        timeout=s.llm_timeout_seconds,
        max_retries=s.llm_max_retries,
        stream_usage=True,
        extra_body=extra or None,
    )


_CUSTOM_CACHE: "OrderedDict[str, BaseChatModel]" = OrderedDict()
_CUSTOM_CACHE_SIZE = 32


def resolve_llm(override: LlmOverride | None, thinking_effort: str | None = None) -> BaseChatModel:
    """返回本次请求使用的对话模型：没有自定义且未覆盖思考强度时复用默认模型；相同配置的客户端缓存复用。"""
    s = get_settings()
    if override is None and not thinking_effort:
        return get_llm()

    if override is None:
        extra = apply_thinking_effort(s.llm_base_url, s.llm_model, s.llm_extra_body, thinking_effort)
        key = json.dumps({"default": True, "extra_body": extra}, sort_keys=True, ensure_ascii=False)
        llm = _CUSTOM_CACHE.get(key)
        if llm is None:
            llm = build_llm(s, extra_body_override=extra or {})
            _CUSTOM_CACHE[key] = llm
            if len(_CUSTOM_CACHE) > _CUSTOM_CACHE_SIZE:
                _CUSTOM_CACHE.popitem(last=False)
        else:
            _CUSTOM_CACHE.move_to_end(key)
        return llm

    extra = apply_thinking_effort(override.base_url, override.model, override.extra_body, thinking_effort)
    payload = override.model_dump()
    payload["extra_body"] = extra
    key = json.dumps(payload, sort_keys=True, ensure_ascii=False)
    llm = _CUSTOM_CACHE.get(key)
    if llm is None:
        llm = build_custom_llm(override, s, extra_body_override=extra or {})
        _CUSTOM_CACHE[key] = llm
        if len(_CUSTOM_CACHE) > _CUSTOM_CACHE_SIZE:
            _CUSTOM_CACHE.popitem(last=False)
    else:
        _CUSTOM_CACHE.move_to_end(key)
    return llm


_CUSTOM_EMB_CACHE: "OrderedDict[str, Embeddings]" = OrderedDict()


@lru_cache
def get_embeddings() -> Embeddings:
    return build_embeddings(get_settings())


def resolve_embeddings(override: EmbeddingOverride | None) -> Embeddings:
    """返回本次请求使用的向量模型；相同配置的客户端缓存复用。"""
    if override is None:
        return get_embeddings()
    key = json.dumps(override.model_dump(), sort_keys=True, ensure_ascii=False)
    emb = _CUSTOM_EMB_CACHE.get(key)
    if emb is None:
        emb = build_custom_embeddings(override, get_settings())
        _CUSTOM_EMB_CACHE[key] = emb
        if len(_CUSTOM_EMB_CACHE) > _CUSTOM_CACHE_SIZE:
            _CUSTOM_EMB_CACHE.popitem(last=False)
    else:
        _CUSTOM_EMB_CACHE.move_to_end(key)
    return emb
