package com.zyh.kbqa.document.parser;

import org.apache.poi.xwpf.usermodel.*;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTDecimalNumber;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPPrBase;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * .docx 解析：按 getBodyElements() 顺序遍历，段落和表格保持原文顺序。
 * 标题优先按样式识别，文档没有使用标题样式时按字号和加粗推断（见 HeadingHeuristic）。
 */
@Component
public class DocxParser implements DocumentParser {

    @Override
    public String fileType() {
        return "docx";
    }

    @Override
    public List<Block> parse(byte[] content) {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(content))) {
            // 第一遍：按原文顺序收集段落特征和表格；第二遍：统一判断标题级别
            List<Object> items = new ArrayList<>();
            List<HeadingHeuristic.Para> paras = new ArrayList<>();
            int defaultSize = defaultFontSize(doc);
            for (IBodyElement element : doc.getBodyElements()) {
                switch (element) {
                    case XWPFParagraph p -> {
                        String text = TextCleaner.clean(p.getText());
                        if (!text.isEmpty()) {
                            HeadingHeuristic.Para para = new HeadingHeuristic.Para(
                                    text, fontSize(p, defaultSize), allBold(p), headingLevel(doc, p));
                            items.add(para);
                            paras.add(para);
                        }
                    }
                    case XWPFTable t -> items.add(t);
                    case XWPFSDT sdt -> {
                        String text = TextCleaner.clean(sdt.getContent().getText());
                        if (!text.isEmpty()) {
                            HeadingHeuristic.Para para = new HeadingHeuristic.Para(text, defaultSize, false, 0);
                            items.add(para);
                            paras.add(para);
                        }
                    }
                    default -> {
                    }
                }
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
            if (item instanceof XWPFTable t) {
                addTable(t, blocks);
                continue;
            }
            HeadingHeuristic.Para para = (HeadingHeuristic.Para) item;
            int level = levels[pi++];
            // 过长的“标题”多半是误用样式的正文
            if (level > 0 && para.text().length() <= 100) {
                blocks.add(Block.heading(blocks.size(), level, para.text()));
            } else {
                blocks.add(Block.paragraph(blocks.size(), para.text()));
            }
        }
        return blocks;
    }

    private int headingLevel(XWPFDocument doc, XWPFParagraph p) {
        String styleId = p.getStyleID();
        if (styleId != null) {
            XWPFStyle style = doc.getStyles() == null ? null : doc.getStyles().getStyle(styleId);
            if (style != null) {
                int level = TextCleaner.headingLevelFromStyle(style.getName());
                if (level > 0) {
                    return level;
                }
                level = outlineLevel(style.getCTStyle().getPPr());
                if (level > 0) {
                    return level;
                }
            }
            int level = TextCleaner.headingLevelFromStyle(styleId);
            if (level > 0) {
                return level;
            }
        }
        return outlineLevel(p.getCTP().getPPr());
    }

    /** 大纲级别 0-8 对应标题 1-9，9 为正文。 */
    private static int outlineLevel(CTPPrBase ppr) {
        if (ppr == null || !ppr.isSetOutlineLvl()) {
            return 0;
        }
        CTDecimalNumber lvl = ppr.getOutlineLvl();
        int v = lvl.getVal() == null ? 9 : lvl.getVal().intValue();
        return v < 9 ? Math.min(v + 1, 6) : 0;
    }

    /** 文档默认字号（半磅），取不到时按五号字 21 计。 */
    private static int defaultFontSize(XWPFDocument doc) {
        try {
            Double size = doc.getStyles() == null ? null : doc.getStyles().getDefaultRunStyle().getFontSizeAsDouble();
            if (size != null && size > 0) {
                return (int) Math.round(size * 2);
            }
        } catch (Exception ignored) {
            // 没有默认样式
        }
        return 21;
    }

    /** 段落中最大的字号（半磅），未单独设置的文字按默认字号计。 */
    private static int fontSize(XWPFParagraph p, int defaultSize) {
        int max = 0;
        for (XWPFRun run : p.getRuns()) {
            if (run.text() == null || run.text().isBlank()) {
                continue;
            }
            Double size = run.getFontSizeAsDouble();
            max = Math.max(max, size == null ? defaultSize : (int) Math.round(size * 2));
        }
        return max == 0 ? defaultSize : max;
    }

    private static boolean allBold(XWPFParagraph p) {
        boolean any = false;
        for (XWPFRun run : p.getRuns()) {
            if (run.text() == null || run.text().isBlank()) {
                continue;
            }
            if (!run.isBold()) {
                return false;
            }
            any = true;
        }
        return any;
    }

    private void addTable(XWPFTable table, List<Block> blocks) {
        List<List<String>> rows = new ArrayList<>();
        for (XWPFTableRow row : table.getRows()) {
            List<String> cells = new ArrayList<>();
            for (XWPFTableCell cell : row.getTableCells()) {
                cells.add(TextCleaner.clean(cell.getText()).replace('\n', ' '));
            }
            if (cells.stream().anyMatch(c -> !c.isEmpty())) {
                rows.add(cells);
            }
        }
        if (!rows.isEmpty()) {
            blocks.add(Block.table(blocks.size(), rows));
        }
    }
}
