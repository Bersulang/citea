package com.zyh.kbqa.document.parser;

import java.util.List;

public interface DocumentParser {

    /** 支持的扩展名（小写，不含点）。 */
    String fileType();

    /**
     * 解析为按原文顺序排列的块。
     *
     * @throws ParseException 文件损坏、编码无法识别等
     */
    List<Block> parse(byte[] content);
}
