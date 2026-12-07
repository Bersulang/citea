package com.zyh.kbqa.chat;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.zyh.kbqa.aiclient.AiClient;
import com.zyh.kbqa.aiclient.AiDtos.*;
import com.zyh.kbqa.common.BizException;
import com.zyh.kbqa.config.ChatProperties;
import com.zyh.kbqa.model.EmbeddingModelService;
import com.zyh.kbqa.model.ModelService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * 问答：Java 作为 BFF，校验归属、保存消息，把 AI 服务的 SSE 流逐条转发给浏览器（技术方案 9.4 节）。
 */
@Slf4j
@Service
public class ChatService {

    private static final Set<String> MODES = Set.of("vector", "bm25", "none");
    private static final Set<String> THINKING_EFFORTS = Set.of("off", "on", "low", "medium", "high");

    private final SessionService sessionService;
    private final ChatSessionMapper sessionMapper;
    private final ChatMessageMapper messageMapper;
    private final MessageCitationMapper citationMapper;
    private final AiClient aiClient;
    private final ModelService modelService;
    private final EmbeddingModelService embeddingModelService;
    private final JsonMapper json;
    private final int maxQuestionLength;
    private final int historyMessages;

    public ChatService(SessionService sessionService, ChatSessionMapper sessionMapper,
                       ChatMessageMapper messageMapper, MessageCitationMapper citationMapper,
                       AiClient aiClient, ModelService modelService, EmbeddingModelService embeddingModelService,
                       JsonMapper json, ChatProperties chat) {
        this.modelService = modelService;
        this.embeddingModelService = embeddingModelService;
        this.sessionService = sessionService;
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.citationMapper = citationMapper;
        this.aiClient = aiClient;
        this.json = json;
        this.maxQuestionLength = chat.maxQuestionLength();
        this.historyMessages = chat.historyMessages();
    }

    /** 在请求线程中完成校验和落库，返回本次提问的上下文。 */
    public ChatTurn prepare(Long userId, Long sessionId, String rawQuestion, String rawMode, Long modelId,
                            String rawModelName, String rawThinkingEffort) {
        ChatSession session = sessionService.requireOwned(sessionId, userId);
        String question = rawQuestion == null ? "" : rawQuestion.strip();
        if (question.isEmpty()) {
            throw BizException.badRequest("问题不能为空");
        }
        if (question.length() > maxQuestionLength) {
            throw BizException.badRequest("问题不能超过 " + maxQuestionLength + " 个字");
        }
        String mode = rawMode == null || rawMode.isBlank() ? "vector" : rawMode;
        if (!MODES.contains(mode)) {
            throw BizException.badRequest("检索方式只能是 vector、bm25 或 none");
        }
        String thinkingEffort = rawThinkingEffort == null || rawThinkingEffort.isBlank()
                ? null : rawThinkingEffort.strip();
        if (thinkingEffort != null && !THINKING_EFFORTS.contains(thinkingEffort)) {
            throw BizException.badRequest("思考强度只能是 off、on、low、medium 或 high");
        }
        // 先解析模型，模型不存在或 Key 无法解密时不写入任何消息
        LlmOverride llm = modelService.resolve(userId, modelId, rawModelName);
        EmbeddingOverride embedding = "vector".equals(mode) ? embeddingModelService.resolveActive(userId) : null;

        ChatMessage userMsg = new ChatMessage();
        userMsg.setSessionId(sessionId);
        userMsg.setActive(true);
        userMsg.setRole(ChatMessage.USER);
        userMsg.setContent(question);
        userMsg.setStatus(ChatMessage.DONE);
        messageMapper.insert(userMsg);

        ChatMessage reply = new ChatMessage();
        reply.setSessionId(sessionId);
        reply.setParentId(userMsg.getId());
        reply.setActive(true);
        reply.setRole(ChatMessage.ASSISTANT);
        reply.setContent("");
        reply.setStatus(ChatMessage.GENERATING);
        reply.setRetrievalMode(mode);
        messageMapper.insert(reply);

        if ("新对话".equals(session.getTitle())) {
            session.setTitle(question.length() > 30 ? question.substring(0, 30) + "…" : question);
        }
        session.setUpdatedAt(OffsetDateTime.now());
        sessionMapper.updateById(session);

        return new ChatTurn(sessionId, session.getKbId(), question, mode, userMsg.getId(), reply.getId(), llm,
                embedding, thinkingEffort);
    }

    /**
     * 重新回答：针对已有的用户提问原地生成一个新的回答版本（不追加重复的用户消息），
     * 并将其设为该提问下的当前激活版本，历史上下文仅取该提问之前的有效对话。
     */
    public ChatTurn prepareRegenerate(Long userId, Long sessionId, Long targetMessageId, String rawMode, Long modelId,
                                      String rawModelName, String rawThinkingEffort) {
        ChatSession session = sessionService.requireOwned(sessionId, userId);
        ChatMessage target = messageMapper.selectById(targetMessageId);
        if (target == null || !Objects.equals(target.getSessionId(), sessionId)) {
            throw BizException.notFound("消息不存在");
        }
        ChatMessage userMsg;
        if (ChatMessage.USER.equals(target.getRole())) {
            userMsg = target;
        } else {
            Long parentId = target.getParentId();
            userMsg = parentId != null ? messageMapper.selectById(parentId)
                    : messageMapper.findPrevUser(sessionId, target.getId());
            if (userMsg == null || !Objects.equals(userMsg.getSessionId(), sessionId)
                    || !ChatMessage.USER.equals(userMsg.getRole())) {
                throw BizException.badRequest("未找到对应的用户提问");
            }
            if (target.getParentId() == null) {
                target.setParentId(userMsg.getId());
                messageMapper.updateById(target);
            }
        }

        String mode = rawMode == null || rawMode.isBlank() ? "vector" : rawMode;
        if (!MODES.contains(mode)) {
            throw BizException.badRequest("检索方式只能是 vector、bm25 或 none");
        }
        String thinkingEffort = rawThinkingEffort == null || rawThinkingEffort.isBlank()
                ? null : rawThinkingEffort.strip();
        if (thinkingEffort != null && !THINKING_EFFORTS.contains(thinkingEffort)) {
            throw BizException.badRequest("思考强度只能是 off、on、low、medium 或 high");
        }
        LlmOverride llm = modelService.resolve(userId, modelId, rawModelName);
        EmbeddingOverride embedding = "vector".equals(mode) ? embeddingModelService.resolveActive(userId) : null;

        messageMapper.deactivateSiblings(sessionId, userMsg.getId());

        ChatMessage reply = new ChatMessage();
        reply.setSessionId(sessionId);
        reply.setParentId(userMsg.getId());
        reply.setActive(true);
        reply.setRole(ChatMessage.ASSISTANT);
        reply.setContent("");
        reply.setStatus(ChatMessage.GENERATING);
        reply.setRetrievalMode(mode);
        messageMapper.insert(reply);

        session.setUpdatedAt(OffsetDateTime.now());
        sessionMapper.updateById(session);

        return new ChatTurn(sessionId, session.getKbId(), userMsg.getContent(), mode, userMsg.getId(), reply.getId(),
                llm, embedding, thinkingEffort);
    }

    public Flux<ServerSentEvent<String>> stream(ChatTurn turn) {
        // 历史仅取当前提问之前的有效对话（含各轮当前激活的回答版本）
        List<HistoryMessage> history = messageMapper.recentBefore(turn.sessionId, turn.userMessageId, historyMessages)
                .stream()
                .map(m -> new HistoryMessage(m.getRole().toLowerCase(Locale.ROOT), m.getContent()))
                .toList();
        ChatRequest req = new ChatRequest(turn.kbId, turn.question, history, turn.mode, turn.llm, turn.embedding,
                turn.thinkingEffort);

        ServerSentEvent<String> start = event("start", Map.of(
                "user_message_id", turn.userMessageId,
                "assistant_message_id", turn.assistantMessageId,
                "parent_id", turn.userMessageId));

        Flux<ServerSentEvent<String>> relay = aiClient.streamChat(req)
                .concatMap(e -> handle(turn, e))
                .onErrorResume(ex -> blocking(() -> fail(turn, ex)))
                // 浏览器断开或点击“停止生成”：取消会一路传到 AI 服务，已生成的内容以 STOPPED 保存
                .doOnCancel(() -> Schedulers.boundedElastic().schedule(() -> stop(turn)));
        return Flux.just(start).concatWith(relay);
    }

    private Mono<ServerSentEvent<String>> handle(ChatTurn turn, ServerSentEvent<String> e) {
        String name = e.event();
        if (name == null) {
            // 心跳注释，原样转发保持连接
            return Mono.just(ServerSentEvent.<String>builder().comment("ping").build());
        }
        return switch (name) {
            case "token" -> {
                turn.append(json.readValue(e.data(), TokenEvent.class).text());
                yield Mono.just(event("token", e.data()));
            }
            case "reasoning" -> {
                turn.appendReasoning(json.readValue(e.data(), TokenEvent.class).text());
                yield Mono.just(event("reasoning", e.data()));
            }
            case "meta" -> {
                turn.meta = json.readValue(e.data(), MetaEvent.class);
                yield Mono.just(event("meta", e.data()));
            }
            case "done" -> blocking(() -> complete(turn, e.data()));
            case "error" -> blocking(() -> failWith(turn, json.readValue(e.data(), ErrorEvent.class).message()));
            default -> Mono.just(event(name, e.data()));
        };
    }

    /** 保存完整回答和引用，再把带 message_id 的 done 事件发给前端。 */
    private ServerSentEvent<String> complete(ChatTurn turn, String data) {
        DoneEvent done = json.readValue(data, DoneEvent.class);
        String status = ChatMessage.NO_EVIDENCE.equals(done.status()) ? ChatMessage.NO_EVIDENCE : ChatMessage.DONE;
        int latency = turn.elapsedMs();

        LambdaUpdateWrapper<ChatMessage> update = new LambdaUpdateWrapper<ChatMessage>()
                .eq(ChatMessage::getId, turn.assistantMessageId)
                .eq(ChatMessage::getStatus, ChatMessage.GENERATING)
                .set(ChatMessage::getContent, turn.answerText())
                .set(ChatMessage::getReasoning, turn.reasoningText())
                .set(ChatMessage::getReasoningMs, done.reasoningMs())
                .set(ChatMessage::getStatus, status)
                .set(ChatMessage::getRewrittenQuery, turn.meta == null ? null : turn.meta.rewrittenQuery())
                .set(ChatMessage::getModelVersion, done.model())
                .set(ChatMessage::getLatencyMs, latency)
                .set(ChatMessage::getTtftMs, done.ttftMs())
                .set(ChatMessage::getPromptTokens, done.usage() == null ? null : done.usage().promptTokens())
                .set(ChatMessage::getCompletionTokens, done.usage() == null ? null : done.usage().completionTokens());
        boolean saved = messageMapper.update(update) > 0;

        List<MessageCitation> citations = new ArrayList<>();
        if (saved && turn.meta != null && done.citations() != null) {
            Map<Integer, Source> byRef = new HashMap<>();
            turn.meta.sources().forEach(s -> byRef.put(s.refNo(), s));
            for (Integer ref : done.citations()) {
                Source s = byRef.get(ref);
                if (s == null) {
                    continue;
                }
                MessageCitation c = new MessageCitation();
                c.setMessageId(turn.assistantMessageId);
                c.setChunkId(s.chunkId());
                c.setRefNo(ref);
                c.setDocName(s.docName());
                c.setChunkIndex(s.chunkIndex());
                c.setScore(s.score());
                citationMapper.insert(c);
                citations.add(c);
            }
        }

        Map<String, Object> payload = new LinkedHashMap<>(json.readValue(data, LinkedHashMap.class));
        payload.put("message_id", turn.assistantMessageId);
        payload.put("latency_ms", latency);
        payload.put("citation_details", citations);
        return event("done", payload);
    }

    private ServerSentEvent<String> fail(ChatTurn turn, Throwable ex) {
        String msg = ex instanceof BizException ? ex.getMessage() : "问答服务异常，请稍后重试";
        if (!(ex instanceof BizException)) {
            log.error("问答流异常 session={}", turn.sessionId, ex);
        }
        return failWith(turn, msg);
    }

    private ServerSentEvent<String> failWith(ChatTurn turn, String message) {
        messageMapper.finishIfGenerating(turn.assistantMessageId, turn.answerText(), turn.reasoningText(), ChatMessage.FAILED);
        return event("error", Map.of("message", message, "message_id", turn.assistantMessageId));
    }

    private void stop(ChatTurn turn) {
        if (messageMapper.finishIfGenerating(turn.assistantMessageId, turn.answerText(), turn.reasoningText(), ChatMessage.STOPPED) > 0) {
            log.info("会话 {} 的回答被用户中断", turn.sessionId);
        }
    }

    private ServerSentEvent<String> event(String name, Object data) {
        String payload = data instanceof String s ? s : json.writeValueAsString(data);
        return ServerSentEvent.builder(payload).event(name).build();
    }

    /** 数据库操作是阻塞的，放到 boundedElastic 线程池执行，不占用响应式线程。 */
    private static <T> Mono<T> blocking(java.util.concurrent.Callable<T> task) {
        return Mono.fromCallable(task).subscribeOn(Schedulers.boundedElastic());
    }
}
