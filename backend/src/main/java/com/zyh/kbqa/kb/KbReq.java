package com.zyh.kbqa.kb;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record KbReq(
        @NotBlank(message = "知识库名称不能为空")
        @Size(max = 100, message = "知识库名称不能超过 100 个字")
        String name,
        @Size(max = 500, message = "描述不能超过 500 个字")
        String description) {
}
