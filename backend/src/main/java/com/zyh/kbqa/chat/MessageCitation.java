package com.zyh.kbqa.chat;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("message_citation")
public class MessageCitation {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long messageId;
    /** 文档删除后为 null，前端显示“来源已删除”。 */
    private Long chunkId;
    private Integer refNo;
    private String docName;
    private Integer chunkIndex;
    private Double score;
}
