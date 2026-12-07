package com.zyh.kbqa.kb;

import com.zyh.kbqa.common.BizException;
import com.zyh.kbqa.document.DocumentMapper;
import com.zyh.kbqa.document.FileStorage;
import com.zyh.kbqa.model.EmbeddingModelService;
import com.zyh.kbqa.model.UserEmbeddingModel;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class KbService {

    private final KnowledgeBaseMapper kbMapper;
    private final EmbeddingModelService embeddingModelService;
    private final DocumentMapper documentMapper;
    private final FileStorage fileStorage;

    /** 校验知识库归属。不存在和不属于当前用户都返回 404，不暴露他人数据是否存在。 */
    public KnowledgeBase requireOwned(Long kbId, Long userId) {
        KnowledgeBase kb = kbMapper.selectById(kbId);
        if (kb == null || !Objects.equals(kb.getUserId(), userId)) {
            throw BizException.notFound("知识库不存在");
        }
        return kb;
    }

    public List<KbVO> list(Long userId) {
        return kbMapper.listWithStats(userId);
    }

    public KnowledgeBase create(Long userId, KbReq req) {
        UserEmbeddingModel emb = embeddingModelService.requireActiveEntity(userId);
        KnowledgeBase kb = new KnowledgeBase();
        kb.setUserId(userId);
        kb.setName(req.name().trim());
        kb.setDescription(req.description());
        // 记录建库时的向量模型和维度；同一知识库内必须保持一致
        kb.setEmbeddingModel(emb.getModel());
        kb.setEmbeddingDim(emb.getDimension());
        kbMapper.insert(kb);
        return kbMapper.selectById(kb.getId());
    }

    public KnowledgeBase update(Long userId, Long kbId, KbReq req) {
        KnowledgeBase kb = requireOwned(kbId, userId);
        kb.setName(req.name().trim());
        kb.setDescription(req.description());
        kb.setUpdatedAt(OffsetDateTime.now());
        kbMapper.updateById(kb);
        return kb;
    }

    public void delete(Long userId, Long kbId) {
        requireOwned(kbId, userId);
        List<String> files = documentMapper.storagePathsOf(kbId);
        // 文档、分块、向量、会话、消息全部由外键级联删除
        kbMapper.deleteById(kbId);
        files.forEach(fileStorage::deleteQuietly);
    }

    /** 把知识库记录的向量模型和维度更新为当前启用配置（重建全部索引前调用）。 */
    public void useCurrentEmbedding(Long userId, Long kbId) {
        UserEmbeddingModel emb = embeddingModelService.requireActiveEntity(userId);
        KnowledgeBase kb = new KnowledgeBase();
        kb.setId(kbId);
        kb.setEmbeddingModel(emb.getModel());
        kb.setEmbeddingDim(emb.getDimension());
        kb.setUpdatedAt(OffsetDateTime.now());
        kbMapper.updateById(kb);
    }

    public void touch(Long kbId) {
        KnowledgeBase kb = new KnowledgeBase();
        kb.setId(kbId);
        kb.setUpdatedAt(OffsetDateTime.now());
        kbMapper.updateById(kb);
    }
}
