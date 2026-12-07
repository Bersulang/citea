package com.zyh.kbqa.document.parser;

import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.model.StyleDescription;
import org.apache.poi.hwpf.usermodel.*;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * .doc（Word 97-2003）解析：逐段读取，表格整体读出后跳过其中的段落。
 * 标题识别规则与 .docx 相同。
 */
@Component
public class DocParser implements DocumentParser {

    @Override
    public String fileType() {
        return "doc";
    }

    @Override
    public List<Block> parse(byte[] content) {
        try (HWPFDocument doc = new HWPFDocument(new ByteArrayInputStream(content))) {
            Range range = doc.getRange();
            List<Object> items = new ArrayList<>();
            List<HeadingHeuristic.Para> paras = new ArrayList<>();
            int n = range.numParagraphs();
            int i = 0;
            while (i < n) {
                Paragraph p = range.getParagraph(i);
                if (p.isInTable()) {
                    Table table = range.getTable(p);
                    items.add(table);
                    // 跳过表格内的全部段落
                    int end = table.getEndOffset();
                    while (i < n && range.getParagraph(i).getStartOffset() < end) {
                        i++;
                    }
                    continue;
                }
                String text = TextCleaner.clean(Range.stripFields(p.text()));
                if (!text.isEmpty()) {
                    HeadingHeuristic.Para para = new HeadingHeuristic.Para(
                            text, fontSize(p), allBold(p), styleLevel(doc, p));
                    items.add(para);
                    paras.add(para);
                }
                i++;
            }
            return toBlocks(items, HeadingHeuristic.levels(paras));
        } catch (Exception e) {
            throw new ParseException("Word 文件已损坏或格式不受支持", e);
        }
    }

    private List<Block> toBlocks(List<Object> items, int[] levels) {
        List<Block> blocks = new ArrayList<>();
        int pi = 0;
        for (Object item : items) {
            if (item instanceof Table t) {
                addTable(t, blocks);
                continue;
            }
            HeadingHeuristic.Para para = (HeadingHeuristic.Para) item;
            int level = levels[pi++];
            if (level > 0 && para.text().length() <= 100) {
                blocks.add(Block.heading(blocks.size(), level, para.text()));
            } else {
                blocks.add(Block.paragraph(blocks.size(), para.text()));
            }
        }
        return blocks;
    }

    private static int styleLevel(HWPFDocument doc, Paragraph p) {
        StyleDescription style = doc.getStyleSheet().getStyleDescription(p.getStyleIndex());
        int level = style == null ? 0 : TextCleaner.headingLevelFromStyle(style.getName());
        if (level == 0) {
            int lvl = p.getLvl();
            level = lvl >= 0 && lvl < 9 ? Math.min(lvl + 1, 6) : 0;
        }
        return level;
    }

    /** 段落中最大的字号（半磅）。 */
    private static int fontSize(Paragraph p) {
        int max = 0;
        for (int r = 0; r < p.numCharacterRuns(); r++) {
            CharacterRun run = p.getCharacterRun(r);
            if (!run.text().isBlank()) {
                max = Math.max(max, run.getFontSize());
            }
        }
        return max;
    }

    private static boolean allBold(Paragraph p) {
        boolean any = false;
        for (int r = 0; r < p.numCharacterRuns(); r++) {
            CharacterRun run = p.getCharacterRun(r);
            if (run.text().isBlank()) {
                continue;
            }
            if (!run.isBold()) {
                return false;
            }
            any = true;
        }
        return any;
    }

    private void addTable(Table table, List<Block> blocks) {
        List<List<String>> rows = new ArrayList<>();
        for (int r = 0; r < table.numRows(); r++) {
            TableRow row = table.getRow(r);
            List<String> cells = new ArrayList<>();
            for (int c = 0; c < row.numCells(); c++) {
                cells.add(TextCleaner.clean(Range.stripFields(row.getCell(c).text())).replace('\n', ' '));
            }
            if (cells.stream().anyMatch(s -> !s.isEmpty())) {
                rows.add(cells);
            }
        }
        if (!rows.isEmpty()) {
            blocks.add(Block.table(blocks.size(), rows));
        }
    }
}
