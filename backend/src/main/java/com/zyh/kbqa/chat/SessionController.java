package com.zyh.kbqa.chat;

import com.zyh.kbqa.common.ApiResult;
import com.zyh.kbqa.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class SessionController {

    private final SessionService sessionService;

    public record TitleReq(String title) {
    }

    @GetMapping("/sessions")
    public ApiResult<List<ChatSession>> listAll() {
        return ApiResult.ok(sessionService.listAll(CurrentUser.id()));
    }

    @GetMapping("/kbs/{kbId}/sessions")
    public ApiResult<List<ChatSession>> list(@PathVariable Long kbId) {
        return ApiResult.ok(sessionService.list(CurrentUser.id(), kbId));
    }

    @PostMapping("/kbs/{kbId}/sessions")
    public ApiResult<ChatSession> create(@PathVariable Long kbId, @RequestBody(required = false) TitleReq req) {
        return ApiResult.ok(sessionService.create(CurrentUser.id(), kbId, req == null ? null : req.title()));
    }

    @PatchMapping("/sessions/{sessionId}")
    public ApiResult<ChatSession> rename(@PathVariable Long sessionId, @RequestBody TitleReq req) {
        return ApiResult.ok(sessionService.rename(CurrentUser.id(), sessionId, req.title()));
    }

    @DeleteMapping("/sessions/{sessionId}")
    public ApiResult<Void> delete(@PathVariable Long sessionId) {
        sessionService.delete(CurrentUser.id(), sessionId);
        return ApiResult.ok();
    }

    @GetMapping("/sessions/{sessionId}/messages")
    public ApiResult<List<ChatMessage>> messages(@PathVariable Long sessionId) {
        return ApiResult.ok(sessionService.messages(CurrentUser.id(), sessionId));
    }

    @PutMapping("/sessions/{sessionId}/messages/{messageId}/activate")
    public ApiResult<Void> activateMessage(@PathVariable Long sessionId, @PathVariable Long messageId) {
        sessionService.activateMessage(CurrentUser.id(), sessionId, messageId);
        return ApiResult.ok();
    }
}
