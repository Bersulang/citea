package com.zyh.kbqa.kb;

import lombok.Data;

import java.time.OffsetDateTime;

@Data
public class KbVO {
    private Long id;
    private String name;
    private String description;
    private String embeddingModel;
    private Integer embeddingDim;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private Integer docCount;
    private Integer readyCount;
}
