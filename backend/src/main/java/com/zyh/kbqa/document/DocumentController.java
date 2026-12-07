package com.zyh.kbqa.document;

import com.zyh.kbqa.common.ApiResult;
import com.zyh.kbqa.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class DocumentController {

    private final DocumentService documentService;

    @GetMapping("/kbs/{kbId}/documents")
    public ApiResult<List<Document>> list(@PathVariable Long kbId) {
        return ApiResult.ok(documentService.list(CurrentUser.id(), kbId));
    }

    @PostMapping(value = "/kbs/{kbId}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResult<List<UploadResult>> upload(@PathVariable Long kbId,
                                                @RequestParam("files") List<MultipartFile> files) {
        return ApiResult.ok(documentService.upload(CurrentUser.id(), kbId, files));
    }

    @DeleteMapping("/documents/{docId}")
    public ApiResult<Void> delete(@PathVariable Long docId) {
        documentService.delete(CurrentUser.id(), docId);
        return ApiResult.ok();
    }

    @PostMapping("/documents/{docId}/reindex")
    public ApiResult<Void> reindex(@PathVariable Long docId) {
        documentService.reindex(CurrentUser.id(), docId);
        return ApiResult.ok();
    }

    /** 按当前配置的嵌入模型重建整个知识库的索引，返回提交重建的文档数。 */
    @PostMapping("/kbs/{kbId}/reindex")
    public ApiResult<Integer> reindexKb(@PathVariable Long kbId) {
        return ApiResult.ok(documentService.reindexKb(CurrentUser.id(), kbId));
    }

    @GetMapping("/documents/{docId}/chunks")
    public ApiResult<List<DocChunk>> chunks(@PathVariable Long docId) {
        return ApiResult.ok(documentService.chunks(CurrentUser.id(), docId));
    }

    @GetMapping("/chunks/{chunkId}")
    public ApiResult<DocumentService.ChunkVO> chunk(@PathVariable Long chunkId) {
        return ApiResult.ok(documentService.chunk(CurrentUser.id(), chunkId));
    }
}
