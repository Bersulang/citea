package com.zyh.kbqa.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 用户自定义的对话模型。 */
@Data
@TableName("user_model")
public class UserModel {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String name;
    private String baseUrl;
    private String model;
    private String enabledModels;
    private String apiKeyEnc;
    private String apiKeyTail;
    private String extraBody;
    private String thinkingMode;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
