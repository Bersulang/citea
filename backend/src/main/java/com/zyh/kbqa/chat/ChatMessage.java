package com.zyh.kbqa.chat;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;

@Data
@TableName("chat_message")
public class ChatMessage {

    public static final String USER = "USER";
    public static final String ASSISTANT = "ASSISTANT";

    public static final String GENERATING = "GENERATING";
    public static final String DONE = "DONE";
    public static final String NO_EVIDENCE = "NO_EVIDENCE";
    public static final String STOPPED = "STOPPED";
    public static final String FAILED = "FAILED";

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long sessionId;
    private Long parentId;
    @TableField("is_active")
    private Boolean active;
    private String role;
    private String content;
    private String reasoning;
    private Integer reasoningMs;
    private String rewrittenQuery;
    private String retrievalMode;
    private String status;
    private String modelVersion;
    private Integer latencyMs;
    private Integer ttftMs;
    private Integer promptTokens;
    private Integer completionTokens;
    private OffsetDateTime createdAt;

    @TableField(exist = false)
    private List<MessageCitation> citations;
}
