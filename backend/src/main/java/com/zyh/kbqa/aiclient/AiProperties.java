package com.zyh.kbqa.aiclient;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** AI 服务连接配置，来自 .env；对话与向量模型配置统一保存在数据库中。 */
@ConfigurationProperties("kbqa.ai")
public record AiProperties(
        String baseUrl,
        String internalToken,
        Duration connectTimeout,
        Duration ingestTimeout,
        Duration chatIdleTimeout) {
}
