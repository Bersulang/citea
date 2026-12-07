package com.zyh.kbqa.chat;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.OffsetDateTime;

@Data
@TableName("chat_session")
public class ChatSession {
    @TableId(type = IdType.AUTO)
    private Long id;
    @JsonIgnore
    private Long userId;
    private Long kbId;
    private String title;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
