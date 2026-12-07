package com.zyh.kbqa.document;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface DocumentMapper extends BaseMapper<Document> {

    @Select("SELECT storage_path FROM document WHERE kb_id = #{kbId}")
    List<String> storagePathsOf(Long kbId);

    /** 按状态条件更新，返回 0 表示状态已被改变（例如文档已删除）。 */
    @Update("""
            UPDATE document SET status = #{to}, error_msg = #{errorMsg}, updated_at = now()
            WHERE id = #{id} AND status = #{from}
            """)
    int transit(@Param("id") Long id, @Param("from") String from, @Param("to") String to,
                @Param("errorMsg") String errorMsg);

    @Update("""
            UPDATE document SET status = 'READY', error_msg = NULL, chunk_count = #{chunkCount},
                   char_count = #{charCount}, updated_at = now()
            WHERE id = #{id} AND status = 'PROCESSING'
            """)
    int markReady(@Param("id") Long id, @Param("chunkCount") int chunkCount, @Param("charCount") int charCount);

    /** 服务重启时，内存中排队或处理中的任务已丢失，统一标记为失败。 */
    @Update("""
            UPDATE document SET status = 'FAILED', error_msg = '服务重启导致处理中断，请点击“重建索引”', updated_at = now()
            WHERE status IN ('PENDING', 'PROCESSING')
            """)
    int failInterrupted();
}
