package com.zyh.kbqa.model;

import com.zyh.kbqa.common.ApiResult;
import com.zyh.kbqa.model.EmbeddingModelDtos.*;
import com.zyh.kbqa.security.CurrentUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/embedding-models")
@RequiredArgsConstructor
public class EmbeddingModelController {

    private final EmbeddingModelService service;

    @GetMapping
    public ApiResult<List<EmbeddingVO>> list() {
        return ApiResult.ok(service.list(CurrentUser.id()));
    }

    @PostMapping
    public ApiResult<EmbeddingVO> create(@Valid @RequestBody EmbeddingReq req) {
        return ApiResult.ok(service.create(CurrentUser.id(), req));
    }

    @PutMapping("/{id}")
    public ApiResult<EmbeddingVO> update(@PathVariable Long id, @Valid @RequestBody EmbeddingReq req) {
        return ApiResult.ok(service.update(CurrentUser.id(), id, req));
    }

    @PostMapping("/{id}/activate")
    public ApiResult<EmbeddingVO> activate(@PathVariable Long id) {
        return ApiResult.ok(service.activate(CurrentUser.id(), id));
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> delete(@PathVariable Long id) {
        service.delete(CurrentUser.id(), id);
        return ApiResult.ok();
    }

    @PostMapping("/discover")
    public ApiResult<List<String>> discover(@Valid @RequestBody EmbeddingDiscoverReq req) {
        return ApiResult.ok(service.discover(CurrentUser.id(), req));
    }

    @PostMapping("/test")
    public ApiResult<EmbeddingTestResult> test(@Valid @RequestBody EmbeddingTestReq req) {
        return ApiResult.ok(service.test(CurrentUser.id(), req));
    }
}
