package com.zyh.kbqa.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;

public final class ModelDtos {

    private ModelDtos() {
    }

    /**
     * 新建或修改模型配置（一个 API Key 下可启用多个模型）。修改时 apiKey 留空表示沿用已保存的 Key。
     */
    public record ModelReq(
            @NotBlank(message = "请填写名称")
            @Size(max = 50, message = "名称不能超过 50 个字")
            String name,
            @NotBlank(message = "请填写接口地址")
            @Size(max = 500, message = "接口地址过长")
            @Pattern(regexp = "^https?://\\S+$", message = "接口地址需以 http:// 或 https:// 开头")
            String baseUrl,
            @Size(max = 100, message = "模型名称过长")
            String model,
            @Size(max = 50, message = "单次最多启用 50 个模型")
            List<String> models,
            @Size(max = 500, message = "API Key 过长")
            String apiKey,
            @Size(max = 2000, message = "附加参数过长")
            String extraBody,
            @Size(max = 16, message = "思考模式值无效")
            String thinkingMode) {
    }

    /**
     * 在线拉取该服务商接口下的可用模型列表。id 不为空且未填写 apiKey 时复用已保存密钥。
     */
    public record DiscoverReq(
            Long id,
            @NotBlank(message = "请填写接口地址")
            @Pattern(regexp = "^https?://\\S+$", message = "接口地址需以 http:// 或 https:// 开头")
            String baseUrl,
            String apiKey) {
    }

    /**
     * 测试连接。id 不为空且未填写 apiKey 时，使用该配置已保存的 Key。
     */
    public record TestReq(
            Long id,
            @NotBlank(message = "请填写接口地址")
            @Pattern(regexp = "^https?://\\S+$", message = "接口地址需以 http:// 或 https:// 开头")
            String baseUrl,
            @NotBlank(message = "请填写模型名称")
            String model,
            String apiKey,
            String extraBody) {
    }

    /** 返回给前端的模型配置信息，API Key 只显示末 4 位。 */
    public record ModelVO(Long id, String name, String baseUrl, String model, List<String> models, String keyMask,
                          String extraBody, String thinkingMode, OffsetDateTime updatedAt) {
        static ModelVO of(UserModel m, List<String> enabledModels) {
            String tm = m.getThinkingMode() == null || m.getThinkingMode().isBlank() ? "auto" : m.getThinkingMode();
            List<String> list = (enabledModels == null || enabledModels.isEmpty())
                    ? List.of(m.getModel()) : enabledModels;
            return new ModelVO(m.getId(), m.getName(), m.getBaseUrl(), m.getModel(), list, "••••" + m.getApiKeyTail(),
                    m.getExtraBody(), tm, m.getUpdatedAt());
        }
    }

    public record TestResult(String model, Integer latencyMs, String reply) {
    }
}
