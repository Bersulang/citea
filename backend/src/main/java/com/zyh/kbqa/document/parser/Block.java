package com.zyh.kbqa.document.parser;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 解析后的原文块，按原文顺序编号。
 *
 * @param idx   原文中的顺序号（来源定位用）
 * @param type  HEADING / PARAGRAPH / TABLE
 * @param level 标题级别 1-6，仅 HEADING 有
 * @param text  标题或段落文字
 * @param rows  表格的行列文字，仅 TABLE 有，第一行视为表头
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Block(int idx, String type, Integer level, String text, List<List<String>> rows) {

    public static final String HEADING = "HEADING";
    public static final String PARAGRAPH = "PARAGRAPH";
    public static final String TABLE = "TABLE";

    public static Block heading(int idx, int level, String text) {
        return new Block(idx, HEADING, level, text, null);
    }

    public static Block paragraph(int idx, String text) {
        return new Block(idx, PARAGRAPH, null, text, null);
    }

    public static Block table(int idx, List<List<String>> rows) {
        return new Block(idx, TABLE, null, null, rows);
    }

    /** 有效文字数（不含空白）。 */
    public int charCount() {
        if (rows != null) {
            return rows.stream().flatMap(List::stream).mapToInt(Block::nonBlankLength).sum();
        }
        return nonBlankLength(text);
    }

    private static int nonBlankLength(String s) {
        return s == null ? 0 : s.replaceAll("\\s", "").length();
    }
}
