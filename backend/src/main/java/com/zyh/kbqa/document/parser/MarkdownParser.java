package com.zyh.kbqa.document.parser;

import org.commonmark.ext.front.matter.YamlFrontMatterBlock;
import org.commonmark.ext.front.matter.YamlFrontMatterExtension;
import org.commonmark.ext.gfm.tables.TableBlock;
import org.commonmark.ext.gfm.tables.TableCell;
import org.commonmark.ext.gfm.tables.TableRow;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.*;
import org.commonmark.parser.Parser;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Markdown（.md / .markdown）解析，基于 CommonMark 标准实现（commonmark-java）。
 * <ul>
 *   <li>ATX（# 标题）和 Setext（下划线式）标题都识别为标题，代码块里的 # 不会被误认；</li>
 *   <li>GFM 表格转成表格块，后续分块时每行带列名；</li>
 *   <li>列表整体作为一个段落，保留层级缩进和序号；代码块保留原样；</li>
 *   <li>YAML 头信息（Obsidian、Hexo 等笔记常见）、分隔线、HTML 注释不计入正文；</li>
 *   <li>链接、图片只保留文字说明，不保留地址。</li>
 * </ul>
 */
@Component
public class MarkdownParser implements DocumentParser {

    private static final Pattern HTML_TAG = Pattern.compile("<[^>]+>");
    private static final int MAX_HEADING_LENGTH = 100;

    private final Parser parser = Parser.builder()
            .extensions(List.of(TablesExtension.create(), YamlFrontMatterExtension.create()))
            .build();

    @Override
    public String fileType() {
        return "md";
    }

    @Override
    public List<Block> parse(byte[] content) {
        String text = TxtParser.decode(content).replace("\r\n", "\n").replace('\r', '\n');
        Node document = parser.parse(text);
        List<Block> blocks = new ArrayList<>();
        for (Node node = document.getFirstChild(); node != null; node = node.getNext()) {
            addBlock(node, blocks);
        }
        return blocks;
    }

    private void addBlock(Node node, List<Block> blocks) {
        switch (node) {
            case Heading h -> {
                String t = TextCleaner.clean(inlineText(h));
                if (t.isEmpty()) {
                    return;
                }
                if (t.length() <= MAX_HEADING_LENGTH) {
                    blocks.add(Block.heading(blocks.size(), Math.min(h.getLevel(), 6), t));
                } else {
                    blocks.add(Block.paragraph(blocks.size(), t));
                }
            }
            case TableBlock table -> addTable(table, blocks);
            case ListBlock list -> {
                // 每行已单独清理过，这里不再合并空格，以保留子列表的缩进
                List<String> lines = new ArrayList<>();
                listLines(list, 0, lines);
                if (!lines.isEmpty()) {
                    blocks.add(Block.paragraph(blocks.size(), String.join("\n", lines)));
                }
            }
            // 引用块按其中的内容处理
            case BlockQuote quote -> {
                for (Node c = quote.getFirstChild(); c != null; c = c.getNext()) {
                    addBlock(c, blocks);
                }
            }
            case YamlFrontMatterBlock ignored -> {
            }
            case ThematicBreak ignored -> {
            }
            default -> addParagraph(blockText(node), blocks);
        }
    }

    private static void addParagraph(String text, List<Block> blocks) {
        String t = TextCleaner.clean(text);
        if (!t.isEmpty()) {
            blocks.add(Block.paragraph(blocks.size(), t));
        }
    }

    /** 段落、代码块、HTML 块等单个块的文字。 */
    private static String blockText(Node node) {
        return switch (node) {
            case FencedCodeBlock code -> stripTrailingNewline(code.getLiteral());
            case IndentedCodeBlock code -> stripTrailingNewline(code.getLiteral());
            case HtmlBlock html -> html.getLiteral().strip().startsWith("<!--")
                    ? "" : HTML_TAG.matcher(html.getLiteral()).replaceAll(" ");
            case ListBlock list -> {
                List<String> lines = new ArrayList<>();
                listLines(list, 0, lines);
                yield String.join("\n", lines);
            }
            default -> inlineText(node);
        };
    }

    /** 列表转成多行文字：无序列表用“-”，有序列表保留序号，子列表缩进两格。 */
    private static void listLines(ListBlock list, int depth, List<String> lines) {
        int number = list instanceof OrderedList ol && ol.getMarkerStartNumber() != null
                ? ol.getMarkerStartNumber() : 1;
        String indent = "  ".repeat(depth);
        for (Node item = list.getFirstChild(); item != null; item = item.getNext()) {
            String marker = list instanceof OrderedList ? (number++) + "." : "-";
            boolean first = true;
            for (Node c = item.getFirstChild(); c != null; c = c.getNext()) {
                if (c instanceof ListBlock sub) {
                    listLines(sub, depth + 1, lines);
                    continue;
                }
                String t = TextCleaner.clean(blockText(c));
                if (t.isEmpty()) {
                    continue;
                }
                for (String line : t.split("\n")) {
                    lines.add(indent + (first ? marker + " " : "  ") + line);
                    first = false;
                }
            }
        }
    }

    private void addTable(TableBlock table, List<Block> blocks) {
        List<List<String>> rows = new ArrayList<>();
        table.accept(new AbstractVisitor() {
            @Override
            public void visit(CustomNode node) {
                if (node instanceof TableRow row) {
                    List<String> cells = new ArrayList<>();
                    for (Node c = row.getFirstChild(); c != null; c = c.getNext()) {
                        if (c instanceof TableCell cell) {
                            cells.add(TextCleaner.clean(inlineText(cell)).replace('\n', ' '));
                        }
                    }
                    if (cells.stream().anyMatch(s -> !s.isEmpty())) {
                        rows.add(cells);
                    }
                } else {
                    visitChildren(node);
                }
            }
        });
        if (!rows.isEmpty()) {
            blocks.add(Block.table(blocks.size(), rows));
        }
    }

    /** 行内文字：保留文字、行内代码、链接文字和图片说明，软换行保留为换行。 */
    private static String inlineText(Node node) {
        StringBuilder sb = new StringBuilder();
        node.accept(new AbstractVisitor() {
            @Override
            public void visit(Text text) {
                sb.append(text.getLiteral());
            }

            @Override
            public void visit(Code code) {
                sb.append(code.getLiteral());
            }

            @Override
            public void visit(SoftLineBreak softLineBreak) {
                sb.append('\n');
            }

            @Override
            public void visit(HardLineBreak hardLineBreak) {
                sb.append('\n');
            }

            @Override
            public void visit(HtmlInline htmlInline) {
                // 行内 HTML 标签不计入正文
            }
        });
        return sb.toString();
    }

    private static String stripTrailingNewline(String s) {
        return s == null ? "" : s.replaceAll("\\n+$", "");
    }
}
