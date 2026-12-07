package com.zyh.kbqa.kb;

import com.zyh.kbqa.common.ApiResult;
import com.zyh.kbqa.security.CurrentUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/kbs")
@RequiredArgsConstructor
public class KbController {

    private final KbService kbService;

    @GetMapping
    public ApiResult<List<KbVO>> list() {
        return ApiResult.ok(kbService.list(CurrentUser.id()));
    }

    @PostMapping
    public ApiResult<KnowledgeBase> create(@Valid @RequestBody KbReq req) {
        return ApiResult.ok(kbService.create(CurrentUser.id(), req));
    }

    @PutMapping("/{kbId}")
    public ApiResult<KnowledgeBase> update(@PathVariable Long kbId, @Valid @RequestBody KbReq req) {
        return ApiResult.ok(kbService.update(CurrentUser.id(), kbId, req));
    }

    @DeleteMapping("/{kbId}")
    public ApiResult<Void> delete(@PathVariable Long kbId) {
        kbService.delete(CurrentUser.id(), kbId);
        return ApiResult.ok();
    }
}
