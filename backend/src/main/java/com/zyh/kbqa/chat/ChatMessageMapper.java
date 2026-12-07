package com.zyh.kbqa.chat;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface ChatMessageMapper extends BaseMapper<ChatMessage> {

    /** 指定用户消息之前的最近有效对话（仅包含用户消息和当前激活的有效回答），按时间正序返回。 */
    @Select("""
            SELECT * FROM (
                SELECT * FROM chat_message
                WHERE session_id = #{sessionId}
                  AND id < #{beforeId}
                  AND (role = 'USER' OR (is_active = TRUE AND status IN ('DONE', 'NO_EVIDENCE')))
                ORDER BY id DESC LIMIT #{limit}
            ) t ORDER BY id
            """)
    List<ChatMessage> recentBefore(@Param("sessionId") Long sessionId,
                                   @Param("beforeId") Long beforeId,
                                   @Param("limit") int limit);

    /** 查找同一会话中位于指定消息之前的最近一条用户提问（用于兼容历史未回填 parent_id 的数据）。 */
    @Select("""
            SELECT * FROM chat_message
            WHERE session_id = #{sessionId}
              AND role = 'USER'
              AND id < #{beforeId}
            ORDER BY id DESC LIMIT 1
            """)
    ChatMessage findPrevUser(@Param("sessionId") Long sessionId, @Param("beforeId") Long beforeId);

    /** 将同一提问下的所有回答版本置为非激活状态。 */
    @Update("""
            UPDATE chat_message SET is_active = FALSE
            WHERE session_id = #{sessionId} AND parent_id = #{parentId} AND role = 'ASSISTANT'
            """)
    int deactivateSiblings(@Param("sessionId") Long sessionId, @Param("parentId") Long parentId);

    /** 将指定回答版本置为当前激活版本。 */
    @Update("""
            UPDATE chat_message SET is_active = TRUE
            WHERE id = #{id} AND session_id = #{sessionId} AND role = 'ASSISTANT'
            """)
    int activateOne(@Param("sessionId") Long sessionId, @Param("id") Long id);

    /** 只更新仍处于生成中的消息，避免中断和完成两条路径互相覆盖。 */
    @Update("""
            UPDATE chat_message SET content = #{content}, reasoning = #{reasoning}, status = #{status}
            WHERE id = #{id} AND status = 'GENERATING'
            """)
    int finishIfGenerating(@Param("id") Long id, @Param("content") String content,
                           @Param("reasoning") String reasoning, @Param("status") String status);
}
