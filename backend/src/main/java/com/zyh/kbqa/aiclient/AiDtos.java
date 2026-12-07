package com.zyh.kbqa.aiclient;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.zyh.kbqa.document.parser.Block;

import java.util.List;
import java.util.Map;

/**
 * 与 Python AI 服务之间的内部接口，字段统一使用 snake_case（见技术方案 8.2 节）。
 */
public final class AiDtos {

    private AiDtos() {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record EmbeddingOverride(
            @JsonProperty("base_url") String baseUrl,
            @JsonProperty("api_key") String apiKey,
            String model,
            Integer dimensions) {

        @Override
        public String toString() {
            return "EmbeddingOverride[" + baseUrl + ", " + model + ", dim=" + dimensions + "]";
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record IngestRequest(
            @JsonProperty("doc_id") Long docId,
            @JsonProperty("kb_id") Long kbId,
            List<Block> blocks,
            EmbeddingOverride embedding) {
    }

    public record IngestResponse(
            @JsonProperty("chunk_count") Integer chunkCount,
            @JsonProperty("char_count") Integer charCount,
            @JsonProperty("embedding_model") String embeddingModel) {
    }

    public record HistoryMessage(String role, String content) {
    }

    /**
     * 本次请求使用的对话模型（用户自定义模型）。为空时 AI 服务使用 .env 中配置的默认模型。
     * 含明文 API Key，只在 Java 与 AI 服务之间的内部接口中传递，不得写入日志。
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LlmOverride(
            @JsonProperty("base_url") String baseUrl,
            @JsonProperty("api_key") String apiKey,
            String model,
            @JsonProperty("extra_body") Map<String, Object> extraBody) {

        @Override
        public String toString() {
            return "LlmOverride[" + baseUrl + ", " + model + "]";
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ChatRequest(
            @JsonProperty("kb_id") Long kbId,
            String question,
            List<HistoryMessage> history,
            String mode,
            LlmOverride llm,
            EmbeddingOverride embedding,
            @JsonProperty("thinking_effort") String thinkingEffort) {
    }

    public record LlmTestRequest(LlmOverride llm) {
    }

    public record LlmTestResponse(
            String model,
            @JsonProperty("latency_ms") Integer latencyMs,
            String reply) {
    }

    public record EmbeddingTestRequest(EmbeddingOverride embedding) {
    }

    public record EmbeddingTestResponse(
            String model,
            Integer dimension,
            @JsonProperty("latency_ms") Integer latencyMs) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LlmDiscoverRequest(
            @JsonProperty("base_url") String baseUrl,
            @JsonProperty("api_key") String apiKey,
            String kind) {
    }

    public record LlmDiscoverResponse(List<String> models) {
    }

    /** meta 事件中的候选来源。 */
    public record Source(
            @JsonProperty("ref_no") Integer refNo,
            @JsonProperty("chunk_id") Long chunkId,
            @JsonProperty("doc_id") Long docId,
            @JsonProperty("doc_name") String docName,
            @JsonProperty("chunk_index") Integer chunkIndex,
            Double score) {
    }

    public record MetaEvent(
            @JsonProperty("rewritten_query") String rewrittenQuery,
            List<Source> sources) {
    }

    public record TokenEvent(String text) {
    }

    public record Usage(
            @JsonProperty("prompt_tokens") Integer promptTokens,
            @JsonProperty("completion_tokens") Integer completionTokens) {
    }

    public record DoneEvent(
            String status,
            List<Integer> citations,
            String model,
            Usage usage,
            @JsonProperty("latency_ms") Integer latencyMs,
            @JsonProperty("ttft_ms") Integer ttftMs,
            @JsonProperty("reasoning_ms") Integer reasoningMs) {
    }

    public record ErrorEvent(String message) {
    }
}
