package com.zyh.kbqa.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 用户保存的向量（嵌入）模型配置。 */
@Data
@TableName("user_embedding_model")
public class UserEmbeddingModel {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String name;
    private String baseUrl;
    private String model;
    private Integer dimension;
    private String apiKeyEnc;
    private String apiKeyTail;
    private Boolean isActive;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
