package com.zyh.kbqa.model;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 自定义模型相关配置。secret 对应 .env 的 MODEL_SECRET，用于加密用户填写的 API Key。 */
@ConfigurationProperties("kbqa.model")
public record ModelProperties(String secret) {
}
