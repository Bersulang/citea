package com.zyh.kbqa.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 上传相关配置，对应 .env 的 UPLOAD_*。 */
@ConfigurationProperties("kbqa.upload")
public record UploadProperties(String dir, int maxFileSizeMb, int maxRequestSizeMb) {

    public long maxFileSizeBytes() {
        return maxFileSizeMb * 1024L * 1024L;
    }
}
