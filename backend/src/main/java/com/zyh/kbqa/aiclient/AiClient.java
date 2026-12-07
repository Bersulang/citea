package com.zyh.kbqa.aiclient;

import com.zyh.kbqa.aiclient.AiDtos.ChatRequest;
import com.zyh.kbqa.aiclient.AiDtos.EmbeddingOverride;
import com.zyh.kbqa.aiclient.AiDtos.EmbeddingTestRequest;
import com.zyh.kbqa.aiclient.AiDtos.EmbeddingTestResponse;
import com.zyh.kbqa.aiclient.AiDtos.IngestRequest;
import com.zyh.kbqa.aiclient.AiDtos.IngestResponse;
import com.zyh.kbqa.aiclient.AiDtos.LlmDiscoverRequest;
import com.zyh.kbqa.aiclient.AiDtos.LlmDiscoverResponse;
import com.zyh.kbqa.aiclient.AiDtos.LlmOverride;
import com.zyh.kbqa.aiclient.AiDtos.LlmTestRequest;
import com.zyh.kbqa.aiclient.AiDtos.LlmTestResponse;
import com.zyh.kbqa.model.EmbeddingModelDtos.EmbeddingTestResult;
import com.zyh.kbqa.model.ModelDtos.TestResult;
import com.zyh.kbqa.common.BizException;
import io.netty.channel.ChannelOption;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Flux;
import reactor.netty.http.client.HttpClient;

import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 调用 Python AI 服务的内部接口。
 */
@Slf4j
@Component
public class AiClient {

    private static final ParameterizedTypeReference<ServerSentEvent<String>> SSE_TYPE =
            new ParameterizedTypeReference<>() {
            };
    private static final Pattern DETAIL = Pattern.compile("\"detail\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");

    private final WebClient webClient;
    private final AiProperties props;

    public AiClient(AiProperties props) {
        this.props = props;
        HttpClient httpClient = HttpClient.create()
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) props.connectTimeout().toMillis());
        this.webClient = WebClient.builder()
                .baseUrl(props.baseUrl())
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .defaultHeader("X-Internal-Token", props.internalToken())
                .build();
    }

    /** 同步入库：分块、向量化、写入 doc_chunk。在异步线程中调用。 */
    public IngestResponse ingest(IngestRequest req) {
        String requestId = newRequestId();
        try {
            return webClient.post().uri("/internal/ingest")
                    .header("X-Request-Id", requestId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(req)
                    .retrieve()
                    .bodyToMono(IngestResponse.class)
                    .block(props.ingestTimeout());
        } catch (WebClientResponseException e) {
            throw new BizException(HttpStatus.BAD_GATEWAY, detailOf(e));
        } catch (WebClientRequestException e) {
            throw new BizException(HttpStatus.SERVICE_UNAVAILABLE, "AI 服务不可用，请确认 Python 服务已启动");
        } catch (IllegalStateException e) {
            // block 超时
            throw new BizException(HttpStatus.GATEWAY_TIMEOUT, "AI 服务处理超时");
        }
    }

    /** 通过服务商 OpenAI 兼容 GET /models 接口拉取可用模型列表（kind: chat / embedding）。 */
    public List<String> discoverModels(String baseUrl, String apiKey, String kind) {
        try {
            LlmDiscoverResponse r = webClient.post().uri("/internal/llm/models")
                    .header("X-Request-Id", newRequestId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(new LlmDiscoverRequest(baseUrl, apiKey, kind))
                    .retrieve()
                    .bodyToMono(LlmDiscoverResponse.class)
                    .block(props.chatIdleTimeout());
            return r == null || r.models() == null ? List.of() : r.models();
        } catch (WebClientResponseException e) {
            throw new BizException(HttpStatus.BAD_GATEWAY, detailOf(e));
        } catch (WebClientRequestException e) {
            throw new BizException(HttpStatus.SERVICE_UNAVAILABLE, "AI 服务不可用，请确认 Python 服务已启动");
        } catch (IllegalStateException e) {
            throw new BizException(HttpStatus.GATEWAY_TIMEOUT, "获取模型列表超时");
        }
    }

    /** 测试向量模型连通性并自动探测返回向量维度。 */
    public EmbeddingTestResult testEmbedding(EmbeddingOverride embedding) {
        try {
            EmbeddingTestResponse r = webClient.post().uri("/internal/embedding/test")
                    .header("X-Request-Id", newRequestId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(new EmbeddingTestRequest(embedding))
                    .retrieve()
                    .bodyToMono(EmbeddingTestResponse.class)
                    .block(props.chatIdleTimeout());
            return r == null ? null : new EmbeddingTestResult(r.model(), r.dimension(), r.latencyMs());
        } catch (WebClientResponseException e) {
            throw new BizException(HttpStatus.BAD_GATEWAY, detailOf(e));
        } catch (WebClientRequestException e) {
            throw new BizException(HttpStatus.SERVICE_UNAVAILABLE, "AI 服务不可用，请确认 Python 服务已启动");
        } catch (IllegalStateException e) {
            throw new BizException(HttpStatus.GATEWAY_TIMEOUT, "向量模型响应超时");
        }
    }

    /** 测试自定义模型能否连通：让模型回复一句话。 */
    public TestResult testLlm(LlmOverride llm) {
        try {
            LlmTestResponse r = webClient.post().uri("/internal/llm/test")
                    .header("X-Request-Id", newRequestId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(new LlmTestRequest(llm))
                    .retrieve()
                    .bodyToMono(LlmTestResponse.class)
                    .block(props.chatIdleTimeout());
            return r == null ? null : new TestResult(r.model(), r.latencyMs(), r.reply());
        } catch (WebClientResponseException e) {
            throw new BizException(HttpStatus.BAD_GATEWAY, detailOf(e));
        } catch (WebClientRequestException e) {
            throw new BizException(HttpStatus.SERVICE_UNAVAILABLE, "AI 服务不可用，请确认 Python 服务已启动");
        } catch (IllegalStateException e) {
            throw new BizException(HttpStatus.GATEWAY_TIMEOUT, "模型响应超时");
        }
    }

    /** 流式问答：原样返回 AI 服务的 SSE 事件流，相邻两条数据超过空闲超时即中断。 */
    public Flux<ServerSentEvent<String>> streamChat(ChatRequest req) {
        String requestId = newRequestId();
        log.info("chat request {} kb={} mode={} model={}", requestId, req.kbId(), req.mode(),
                req.llm() == null ? "default" : req.llm().model());
        return webClient.post().uri("/internal/chat")
                .header("X-Request-Id", requestId)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM)
                .bodyValue(req)
                .retrieve()
                .bodyToFlux(SSE_TYPE)
                .timeout(props.chatIdleTimeout())
                .onErrorMap(WebClientResponseException.class,
                        e -> new BizException(HttpStatus.BAD_GATEWAY, detailOf(e)))
                .onErrorMap(WebClientRequestException.class,
                        e -> new BizException(HttpStatus.SERVICE_UNAVAILABLE, "AI 服务不可用，请稍后重试"))
                .onErrorMap(java.util.concurrent.TimeoutException.class,
                        e -> new BizException(HttpStatus.GATEWAY_TIMEOUT, "AI 服务响应超时，请稍后重试"));
    }

    /** 取出 FastAPI 错误响应中的 detail 字段作为提示。 */
    private static String detailOf(WebClientResponseException e) {
        Matcher m = DETAIL.matcher(e.getResponseBodyAsString());
        if (m.find()) {
            return m.group(1).replace("\\\"", "\"");
        }
        return "AI 服务返回错误（HTTP " + e.getStatusCode().value() + "）";
    }

    private static String newRequestId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
