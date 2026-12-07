package com.zyh.kbqa.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;

public final class EmbeddingModelDtos {

    private EmbeddingModelDtos() {
    }

    /** 新建或编辑向量模型。dimension 留空或 <=0 时，后端测试连接自动识别维度。 */
    public record EmbeddingReq(
            @NotBlank(message = "请填写名称")
            @Size(max = 50, message = "名称不能超过 50 个字")
            String name,
            @NotBlank(message = "请填写接口地址")
            @Size(max = 500, message = "接口地址过长")
            @Pattern(regexp = "^https?://\\S+$", message = "接口地址需以 http:// 或 https:// 开头")
            String baseUrl,
            @NotBlank(message = "请填写向量模型名称")
            @Size(max = 100, message = "模型名称过长")
            String model,
            Integer dimension,
            @Size(max = 500, message = "API Key 过长")
            String apiKey,
            Boolean active) {
    }

    public record EmbeddingDiscoverReq(
            Long id,
            @NotBlank(message = "请填写接口地址")
            @Pattern(regexp = "^https?://\\S+$", message = "接口地址需以 http:// 或 https:// 开头")
            String baseUrl,
            String apiKey) {
    }

    public record EmbeddingTestReq(
            Long id,
            @NotBlank(message = "请填写接口地址")
            @Pattern(regexp = "^https?://\\S+$", message = "接口地址需以 http:// 或 https:// 开头")
            String baseUrl,
            @NotBlank(message = "请填写向量模型名称")
            String model,
            Integer dimension,
            String apiKey) {
    }

    public record EmbeddingTestResult(String model, Integer dimension, Integer latencyMs) {
    }

    public record EmbeddingVO(Long id, String name, String baseUrl, String model, Integer dimension,
                              String keyMask, boolean active, OffsetDateTime updatedAt) {
        static EmbeddingVO of(UserEmbeddingModel m) {
            return new EmbeddingVO(m.getId(), m.getName(), m.getBaseUrl(), m.getModel(), m.getDimension(),
                    "••••" + m.getApiKeyTail(), Boolean.TRUE.equals(m.getIsActive()), m.getUpdatedAt());
        }
    }
}
