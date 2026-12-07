package com.zyh.kbqa.system;

import com.zyh.kbqa.common.ApiResult;
import com.zyh.kbqa.config.ChatProperties;
import com.zyh.kbqa.config.UploadProperties;
import com.zyh.kbqa.model.EmbeddingModelService;
import com.zyh.kbqa.model.ModelDtos.ModelVO;
import com.zyh.kbqa.model.ModelService;
import com.zyh.kbqa.model.UserEmbeddingModel;
import com.zyh.kbqa.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Optional;

@RestController
@RequestMapping("/api/system")
@RequiredArgsConstructor
public class SystemController {

    private final UploadProperties upload;
    private final ChatProperties chat;
    private final ModelService modelService;
    private final EmbeddingModelService embeddingModelService;

    public record SystemInfo(String llmModel, String embeddingModel, Integer embeddingDim,
                             int maxQuestionLength, int maxFileSizeMb, int maxRequestSizeMb) {
    }

    @GetMapping("/info")
    public ApiResult<SystemInfo> info() {
        Long userId = CurrentUser.id();
        List<ModelVO> llms = modelService.list(userId);
        String llmModel = llms.isEmpty() ? null : llms.get(0).model();
        Optional<UserEmbeddingModel> emb = embeddingModelService.findActive(userId);
        return ApiResult.ok(new SystemInfo(
                llmModel,
                emb.map(UserEmbeddingModel::getModel).orElse(null),
                emb.map(UserEmbeddingModel::getDimension).orElse(null),
                chat.maxQuestionLength(),
                upload.maxFileSizeMb(),
                upload.maxRequestSizeMb()));
    }
}
