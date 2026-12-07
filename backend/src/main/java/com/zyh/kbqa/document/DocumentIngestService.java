package com.zyh.kbqa.document;

import com.zyh.kbqa.aiclient.AiClient;
import com.zyh.kbqa.aiclient.AiDtos.EmbeddingOverride;
import com.zyh.kbqa.aiclient.AiDtos.IngestRequest;
import com.zyh.kbqa.aiclient.AiDtos.IngestResponse;
import com.zyh.kbqa.document.parser.Block;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 异步入库：PENDING → PROCESSING → 调用 AI 服务分块并向量化 → READY / FAILED。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentIngestService {

    private final DocumentMapper documentMapper;
    private final AiClient aiClient;

    @Async("ingestExecutor")
    public void ingestAsync(Long docId, Long kbId, List<Block> blocks, EmbeddingOverride embedding) {
        if (documentMapper.transit(docId, Document.PENDING, Document.PROCESSING, null) == 0) {
            return; // 文档已被删除
        }
        try {
            IngestResponse resp = aiClient.ingest(new IngestRequest(docId, kbId, blocks, embedding));
            int charCount = blocks.stream().mapToInt(Block::charCount).sum();
            documentMapper.markReady(docId, resp.chunkCount(), charCount);
            log.info("文档 {} 入库完成：{} 个分块", docId, resp.chunkCount());
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            log.warn("文档 {} 入库失败：{}", docId, msg);
            documentMapper.transit(docId, Document.PROCESSING, Document.FAILED,
                    msg.length() > 900 ? msg.substring(0, 900) : msg);
        }
    }
}
