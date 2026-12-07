package com.zyh.kbqa.kb;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface KnowledgeBaseMapper extends BaseMapper<KnowledgeBase> {

    @Select("""
            SELECT kb.id, kb.name, kb.description, kb.embedding_model, kb.embedding_dim,
                   kb.created_at, kb.updated_at,
                   COUNT(d.id) AS doc_count,
                   COUNT(d.id) FILTER (WHERE d.status = 'READY') AS ready_count
            FROM knowledge_base kb
            LEFT JOIN document d ON d.kb_id = kb.id
            WHERE kb.user_id = #{userId}
            GROUP BY kb.id
            ORDER BY kb.updated_at DESC
            """)
    List<KbVO> listWithStats(Long userId);
}
