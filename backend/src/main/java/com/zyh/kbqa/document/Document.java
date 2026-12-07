package com.zyh.kbqa.document;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.OffsetDateTime;

@Data
@TableName("document")
public class Document {

    public static final String PENDING = "PENDING";
    public static final String PROCESSING = "PROCESSING";
    public static final String READY = "READY";
    public static final String FAILED = "FAILED";

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long kbId;
    @JsonIgnore
    private Long userId;
    private String fileName;
    private String fileType;
    private Long fileSize;
    @JsonIgnore
    private String storagePath;
    private String sha256;
    private String status;
    private String errorMsg;
    private Integer charCount;
    private Integer chunkCount;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
