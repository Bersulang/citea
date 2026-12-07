package com.zyh.kbqa.model;

import com.zyh.kbqa.common.ApiResult;
import com.zyh.kbqa.model.ModelDtos.DiscoverReq;
import com.zyh.kbqa.model.ModelDtos.ModelReq;
import com.zyh.kbqa.model.ModelDtos.ModelVO;
import com.zyh.kbqa.model.ModelDtos.TestReq;
import com.zyh.kbqa.model.ModelDtos.TestResult;
import com.zyh.kbqa.security.CurrentUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** 自定义对话模型。系统默认模型来自 .env，不在此列出，见 /api/system/info。 */
@RestController
@RequestMapping("/api/models")
@RequiredArgsConstructor
public class ModelController {

    private final ModelService modelService;

    @GetMapping
    public ApiResult<List<ModelVO>> list() {
        return ApiResult.ok(modelService.list(CurrentUser.id()));
    }

    @PostMapping
    public ApiResult<ModelVO> create(@Valid @RequestBody ModelReq req) {
        return ApiResult.ok(modelService.create(CurrentUser.id(), req));
    }

    @PutMapping("/{id}")
    public ApiResult<ModelVO> update(@PathVariable Long id, @Valid @RequestBody ModelReq req) {
        return ApiResult.ok(modelService.update(CurrentUser.id(), id, req));
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        modelService.delete(CurrentUser.id(), id);
        return ApiResult.ok();
    }

    @PostMapping("/discover")
    public ApiResult<List<String>> discover(@Valid @RequestBody DiscoverReq req) {
        return ApiResult.ok(modelService.discover(CurrentUser.id(), req));
    }

    @PostMapping("/test")
    public ApiResult<TestResult> test(@Valid @RequestBody TestReq req) {
        return ApiResult.ok(modelService.test(CurrentUser.id(), req));
    }
}
