package com.zyh.kbqa.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 问答相关配置，对应 .env 的 QUESTION_MAX_LENGTH、*_HISTORY_TURNS。 */
@ConfigurationProperties("kbqa.chat")
public record ChatProperties(int maxQuestionLength, int rewriteHistoryTurns, int answerHistoryTurns) {

    /** 传给 AI 服务的历史消息条数：两种用途中较大的轮数 × 2（一问一答）。 */
    public int historyMessages() {
        return Math.max(rewriteHistoryTurns, answerHistoryTurns) * 2;
    }
}
