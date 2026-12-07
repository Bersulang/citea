package com.zyh.kbqa.chat;

import com.zyh.kbqa.aiclient.AiDtos.EmbeddingOverride;
import com.zyh.kbqa.aiclient.AiDtos.LlmOverride;
import com.zyh.kbqa.aiclient.AiDtos.MetaEvent;

/**
 * 一次提问的上下文：在流式转发过程中累积回答文字，并记住检索到的来源，供保存引用时使用。
 */
final class ChatTurn {

    final Long sessionId;
    final Long kbId;
    final String question;
    final String mode;
    final Long userMessageId;
    final Long assistantMessageId;
    /** 本次提问使用的对话模型 */
    final LlmOverride llm;
    /** 语义检索使用的向量模型（仅 vector 模式需要） */
    final EmbeddingOverride embedding;
    /** 思考强度：off / on / low / medium / high，可为空 */
    final String thinkingEffort;
    final long startNanos = System.nanoTime();
    final StringBuilder answer = new StringBuilder();
    final StringBuilder reasoning = new StringBuilder();
    volatile MetaEvent meta;

    ChatTurn(Long sessionId, Long kbId, String question, String mode, Long userMessageId, Long assistantMessageId,
             LlmOverride llm, EmbeddingOverride embedding, String thinkingEffort) {
        this.llm = llm;
        this.embedding = embedding;
        this.thinkingEffort = thinkingEffort;
        this.sessionId = sessionId;
        this.kbId = kbId;
        this.question = question;
        this.mode = mode;
        this.userMessageId = userMessageId;
        this.assistantMessageId = assistantMessageId;
    }

    int elapsedMs() {
        return (int) ((System.nanoTime() - startNanos) / 1_000_000);
    }

    synchronized String answerText() {
        return answer.toString();
    }

    synchronized void append(String text) {
        answer.append(text);
    }

    synchronized String reasoningText() {
        return reasoning.length() == 0 ? null : reasoning.toString();
    }

    synchronized void appendReasoning(String text) {
        reasoning.append(text);
    }
}
