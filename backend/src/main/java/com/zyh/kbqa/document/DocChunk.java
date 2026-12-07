package com.zyh.kbqa.document;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 分块（只读，向量列不映射）。 */
@Data
@TableName("doc_chunk")
public class DocChunk {
    private Long id;
    private Long docId;
    private Long kbId;
    private Integer chunkIndex;
    private String headingPath;
    private String sourceType;
    private Integer startBlock;
    private Integer endBlock;
    private String content;
    private Integer charCount;
}
