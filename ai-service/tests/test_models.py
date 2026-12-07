"""自定义模型：请求参数与模型客户端的构建（不访问网络）。"""
from langchain_core.messages import AIMessageChunk

from app.models import (
    EmbeddingOverride,
    LlmOverride,
    ReasoningChatOpenAI,
    apply_thinking_effort,
    filter_chat_models,
    filter_embedding_models,
    resolve_embeddings,
    resolve_llm,
)
from app.rag.pipeline import ChatRequest, ThinkTagSplitter


def test_chat_request_accepts_llm_override():
    req = ChatRequest.model_validate({
        "kb_id": 1, "question": "什么是 RDB？", "thinking_effort": "high",
        "llm": {"base_url": "https://api.example.com/v1", "api_key": "sk-test", "model": "my-model",
                "extra_body": {"thinking": {"type": "disabled"}}},
        "embedding": {"base_url": "https://api.example.com/v1", "api_key": "sk-emb", "model": "text-embedding-v4",
                      "dimensions": 1024},
    })
    assert req.llm.model == "my-model"
    assert req.llm.extra_body == {"thinking": {"type": "disabled"}}
    assert req.embedding.model == "text-embedding-v4"
    assert req.embedding.dimensions == 1024
    assert req.thinking_effort == "high"
    # API Key 不出现在对象的字符串表示中，避免写入日志
    assert "sk-test" not in repr(req.llm)
    assert "sk-emb" not in repr(req.embedding)


def test_resolve_llm_and_embeddings_reuse_client():
    o = LlmOverride(base_url="https://api.example.com/v1", api_key="sk-test", model="my-model")
    llm = resolve_llm(o)
    assert llm.model_name == "my-model"
    assert str(llm.openai_api_base) == "https://api.example.com/v1"
    assert resolve_llm(LlmOverride(**o.model_dump())) is llm

    e = EmbeddingOverride(base_url="https://api.example.com/v1", api_key="sk-emb", model="text-embedding-v4", dimensions=1024)
    emb = resolve_embeddings(e)
    assert emb.model == "text-embedding-v4"
    assert resolve_embeddings(EmbeddingOverride(**e.model_dump())) is emb


def test_apply_thinking_effort_provider_mappings():
    assert apply_thinking_effort("https://api.deepseek.com/v1", "deepseek-flash", None, "on") == {
        "thinking": {"type": "enabled"}
    }
    assert apply_thinking_effort("https://api.deepseek.com/v1", "deepseek-flash", None, "off") == {
        "thinking": {"type": "disabled"}
    }
    assert apply_thinking_effort(
        "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen3-plus", None, "high"
    ) == {"enable_thinking": True, "thinking_budget": 12288}
    assert apply_thinking_effort("https://api.openai.com/v1", "o3", None, "medium") == {
        "reasoning_effort": "medium"
    }


def test_reasoning_chat_openai_preserves_reasoning_content():
    llm = ReasoningChatOpenAI(model="deepseek-flash", api_key="sk-test", base_url="https://api.deepseek.com/v1")
    gen = llm._convert_chunk_to_generation_chunk(
        {"choices": [{"delta": {"role": "assistant", "content": "", "reasoning_content": "先分析问题"}}]},
        AIMessageChunk,
        {},
    )
    assert gen is not None
    assert gen.message.additional_kwargs.get("reasoning_content") == "先分析问题"


def test_think_tag_splitter_streams_across_boundaries():
    sp = ThinkTagSplitter()
    events = []
    for part in ["<thi", "nk>思考一", "下</th", "ink>最终回答"]:
        events.extend(sp.feed(part))
    events.extend(sp.flush())
    reasoning = "".join(t for k, t in events if k == "reasoning")
    answer = "".join(t for k, t in events if k == "token")
    assert reasoning == "思考一下"
    assert answer == "最终回答"


def test_filter_chat_models_removes_non_chat_entries():
    raw = [
        "glm-4.7",
        "glm-4-flash",
        "embedding-3",
        "cogview-4",
        "cogvideox-2",
        "text-embedding-v4",
        "whisper-1",
        "tts-1",
        "deepseek-reasoner",
        "glm-4.7",
    ]
    assert filter_chat_models(raw) == ["deepseek-reasoner", "glm-4-flash", "glm-4.7"]
    assert filter_embedding_models(raw) == ["embedding-3", "text-embedding-v4"]
