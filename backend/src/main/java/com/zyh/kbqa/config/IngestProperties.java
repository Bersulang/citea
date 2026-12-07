package com.zyh.kbqa.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 入库线程池配置，对应 .env 的 INGEST_*。 */
@ConfigurationProperties("kbqa.ingest")
public record IngestProperties(int threads, int queueCapacity) {
}
