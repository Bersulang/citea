package com.zyh.kbqa.chat;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.zyh.kbqa.common.BizException;
import com.zyh.kbqa.kb.KbService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SessionService {

    private final ChatSessionMapper sessionMapper;
    private final ChatMessageMapper messageMapper;
    private final MessageCitationMapper citationMapper;
    private final KbService kbService;

    public ChatSession requireOwned(Long sessionId, Long userId) {
        ChatSession s = sessionMapper.selectById(sessionId);
        if (s == null || !Objects.equals(s.getUserId(), userId)) {
            throw BizException.notFound("会话不存在");
        }
        return s;
    }

    public List<ChatSession> listAll(Long userId) {
        return sessionMapper.selectList(new LambdaQueryWrapper<ChatSession>()
                .eq(ChatSession::getUserId, userId)
                .orderByDesc(ChatSession::getUpdatedAt));
    }

    public List<ChatSession> list(Long userId, Long kbId) {
        kbService.requireOwned(kbId, userId);
        return sessionMapper.selectList(new LambdaQueryWrapper<ChatSession>()
                .eq(ChatSession::getKbId, kbId)
                .orderByDesc(ChatSession::getUpdatedAt));
    }

    public ChatSession create(Long userId, Long kbId, String title) {
        kbService.requireOwned(kbId, userId);
        ChatSession s = new ChatSession();
        s.setUserId(userId);
        s.setKbId(kbId);
        s.setTitle(title == null || title.isBlank() ? "新对话" : title.strip());
        sessionMapper.insert(s);
        return sessionMapper.selectById(s.getId());
    }

    public ChatSession rename(Long userId, Long sessionId, String title) {
        ChatSession s = requireOwned(sessionId, userId);
        if (title == null || title.isBlank() || title.length() > 100) {
            throw BizException.badRequest("标题为 1-100 个字");
        }
        s.setTitle(title.strip());
        s.setUpdatedAt(OffsetDateTime.now());
        sessionMapper.updateById(s);
        return s;
    }

    public void delete(Long userId, Long sessionId) {
        requireOwned(sessionId, userId);
        sessionMapper.deleteById(sessionId);
    }

    public List<ChatMessage> messages(Long userId, Long sessionId) {
        requireOwned(sessionId, userId);
        List<ChatMessage> messages = messageMapper.selectList(new LambdaQueryWrapper<ChatMessage>()
                .eq(ChatMessage::getSessionId, sessionId)
                .orderByAsc(ChatMessage::getId));
        List<Long> ids = messages.stream().map(ChatMessage::getId).toList();
        if (!ids.isEmpty()) {
            Map<Long, List<MessageCitation>> byMessage = citationMapper.selectList(
                            new LambdaQueryWrapper<MessageCitation>()
                                    .in(MessageCitation::getMessageId, ids)
                                    .orderByAsc(MessageCitation::getRefNo))
                    .stream().collect(Collectors.groupingBy(MessageCitation::getMessageId));
            messages.forEach(m -> m.setCitations(byMessage.getOrDefault(m.getId(), List.of())));
        }
        return messages;
    }

    /** 切换某条用户提问下当前展示/激活的回答版本。 */
    public void activateMessage(Long userId, Long sessionId, Long messageId) {
        requireOwned(sessionId, userId);
        ChatMessage target = messageMapper.selectById(messageId);
        if (target == null || !Objects.equals(target.getSessionId(), sessionId)
                || !ChatMessage.ASSISTANT.equals(target.getRole())) {
            throw BizException.notFound("回答消息不存在");
        }
        Long parentId = target.getParentId();
        if (parentId == null) {
            ChatMessage prev = messageMapper.findPrevUser(sessionId, target.getId());
            if (prev == null) {
                return;
            }
            parentId = prev.getId();
            target.setParentId(parentId);
            messageMapper.updateById(target);
        }
        messageMapper.deactivateSiblings(sessionId, parentId);
        messageMapper.activateOne(sessionId, target.getId());
    }
}
