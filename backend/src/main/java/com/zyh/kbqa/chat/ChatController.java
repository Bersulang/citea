package com.zyh.kbqa.chat;

import com.zyh.kbqa.security.CurrentUser;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

@RestController
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;

    /**
     * mode：vector（默认）/ bm25 / none，后两种用于对照演示。
     * modelId：已保存模型配置的 ID，为空时使用环境默认模型。
     * modelName：同一 API Key 配置下启用的具体模型名称，可为空（默认该配置的主模型）。
     * thinkingEffort：思考强度（off / on / low / medium / high），为空时沿用模型默认配置。
     */
    public record AskReq(String question, String mode, Long modelId, String modelName, String thinkingEffort) {
    }

    public record RegenerateReq(String mode, Long modelId, String modelName, String thinkingEffort) {
    }

    @PostMapping(value = "/api/sessions/{sessionId}/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> chat(@PathVariable Long sessionId, @RequestBody AskReq req,
                                              HttpServletResponse response) {
        // 防止 Nginx 等代理缓冲流式响应
        response.setHeader("X-Accel-Buffering", "no");
        response.setHeader("Cache-Control", "no-cache");
        ChatTurn turn = chatService.prepare(CurrentUser.id(), sessionId, req.question(), req.mode(), req.modelId(),
                req.modelName(), req.thinkingEffort());
        return chatService.stream(turn);
    }

    @PostMapping(value = "/api/sessions/{sessionId}/messages/{messageId}/regenerate", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> regenerate(@PathVariable Long sessionId, @PathVariable Long messageId,
                                                    @RequestBody(required = false) RegenerateReq req,
                                                    HttpServletResponse response) {
        response.setHeader("X-Accel-Buffering", "no");
        response.setHeader("Cache-Control", "no-cache");
        String mode = req == null ? null : req.mode();
        Long modelId = req == null ? null : req.modelId();
        String modelName = req == null ? null : req.modelName();
        String thinkingEffort = req == null ? null : req.thinkingEffort();
        ChatTurn turn = chatService.prepareRegenerate(CurrentUser.id(), sessionId, messageId, mode, modelId,
                modelName, thinkingEffort);
        return chatService.stream(turn);
    }
}
