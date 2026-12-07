package com.zyh.kbqa.document.parser;

import org.apache.poi.xwpf.usermodel.*;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ParserTest {

    private static byte[] save(XWPFDocument doc) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc.write(out);
        doc.close();
        return out.toByteArray();
    }

    private static void para(XWPFDocument doc, String text, String styleId, Integer size, boolean bold) {
        XWPFParagraph p = doc.createParagraph();
        if (styleId != null) {
            p.setStyle(styleId);
        }
        XWPFRun r = p.createRun();
        r.setText(text);
        if (size != null) {
            r.setFontSize(size);
        }
        r.setBold(bold);
    }

    @Test
    void docxWithHeadingStylesAndTableKeepsOrder() throws Exception {
        XWPFDocument doc = new XWPFDocument();
        para(doc, "第一章 Redis", "Heading1", null, false);
        para(doc, "Redis 是基于内存的键值数据库。", null, null, false);
        XWPFTable t = doc.createTable(2, 2);
        t.getRow(0).getCell(0).setText("方式");
        t.getRow(0).getCell(1).setText("优点");
        t.getRow(1).getCell(0).setText("RDB");
        t.getRow(1).getCell(1).setText("恢复快");
        para(doc, "1.1 持久化", "Heading2", null, false);
        para(doc, "加粗的强调句不是标题", null, null, true);

        List<Block> blocks = new DocxParser().parse(save(doc));

        assertEquals(List.of("HEADING", "PARAGRAPH", "TABLE", "HEADING", "PARAGRAPH"),
                blocks.stream().map(Block::type).toList());
        assertEquals(1, blocks.get(0).level());
        assertEquals(2, blocks.get(3).level());
        assertEquals(List.of("RDB", "恢复快"), blocks.get(2).rows().get(1));
        // 已使用标题样式的文档，不再把加粗段落猜成标题
        assertEquals("PARAGRAPH", blocks.get(4).type());
    }

    @Test
    void docxWithoutStylesInfersHeadingsFromFontSize() throws Exception {
        XWPFDocument doc = new XWPFDocument();
        para(doc, "MySQL 索引笔记", null, 24, true);
        para(doc, "InnoDB 默认使用 B+ 树索引，叶子节点之间用双向链表相连。", null, 12, false);
        para(doc, "最左前缀原则", null, 18, true);
        para(doc, "联合索引 (a, b, c) 可以用于 a、a,b、a,b,c 三种条件。", null, 12, false);
        para(doc, "注意事项：", null, 12, true);

        List<Block> blocks = new DocxParser().parse(save(doc));

        assertEquals("HEADING", blocks.get(0).type());
        assertEquals(1, blocks.get(0).level());
        assertEquals("HEADING", blocks.get(2).type());
        assertEquals(2, blocks.get(2).level());
        assertEquals("PARAGRAPH", blocks.get(1).type());
        // 以冒号结尾的加粗短句是引导语，不是标题
        assertEquals("PARAGRAPH", blocks.get(4).type());
    }

    @Test
    void corruptedDocxIsRejected() {
        assertThrows(ParseException.class, () -> new DocxParser().parse("PK\u0003\u0004broken".getBytes()));
    }

    @Test
    void txtDecodesGbkAndSplitsHeadings() {
        String text = "# 第一章 网络\n\nTCP 是面向连接的协议。\n第二节 三次握手\n客户端发送 SYN。";
        List<Block> blocks = new TxtParser().parse(text.getBytes(Charset.forName("GBK")));

        assertEquals("HEADING", blocks.get(0).type());
        assertEquals("第一章 网络", blocks.get(0).text());
        assertEquals("TCP 是面向连接的协议。", blocks.get(1).text());
        assertEquals(2, blocks.get(2).level());
        assertEquals("客户端发送 SYN。", blocks.get(3).text());
    }

    @Test
    void txtWithUtf8BomIsDecoded() {
        byte[] body = "内容".getBytes(StandardCharsets.UTF_8);
        byte[] withBom = new byte[body.length + 3];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(body, 0, withBom, 3, body.length);
        assertEquals("内容", new TxtParser().parse(withBom).getFirst().text());
    }

    @Test
    void markdownKeepsStructureAndSkipsNoise() {
        String md = """
                ---
                title: Redis 笔记
                tags: [数据库]
                ---

                # Redis 复习笔记

                Redis 是基于**内存**的键值数据库，详见[官方文档](https://redis.io)。

                持久化方式
                ----------

                | 方式 | 优点 | 缺点 |
                | --- | --- | --- |
                | RDB | 恢复快 | 可能丢数据 |
                | AOF | 数据完整 | 文件大 |

                ```bash
                # 这一行在代码块里，不是标题
                redis-cli ping
                ```

                - 缓存穿透：布隆过滤器
                  - 或缓存空值
                - 缓存击穿：互斥锁

                > 引用中的内容也要保留

                ![架构图](arch.png)

                <!-- 注释不计入正文 -->
                """;
        List<Block> blocks = new MarkdownParser().parse(md.getBytes(StandardCharsets.UTF_8));

        assertEquals(List.of("HEADING", "PARAGRAPH", "HEADING", "TABLE", "PARAGRAPH", "PARAGRAPH", "PARAGRAPH", "PARAGRAPH"),
                blocks.stream().map(Block::type).toList());
        assertEquals("Redis 复习笔记", blocks.get(0).text());
        assertEquals(1, blocks.get(0).level());
        // 链接只保留文字，强调符号去掉
        assertEquals("Redis 是基于内存的键值数据库，详见官方文档。", blocks.get(1).text());
        // Setext 风格的二级标题
        assertEquals(2, blocks.get(2).level());
        assertEquals("持久化方式", blocks.get(2).text());
        assertEquals(List.of("方式", "优点", "缺点"), blocks.get(3).rows().get(0));
        assertEquals(List.of("AOF", "数据完整", "文件大"), blocks.get(3).rows().get(2));
        // 代码块中的 # 不被当成标题
        assertTrue(blocks.get(4).text().startsWith("# 这一行在代码块里"));
        assertEquals("- 缓存穿透：布隆过滤器\n  - 或缓存空值\n- 缓存击穿：互斥锁", blocks.get(5).text());
        assertEquals("引用中的内容也要保留", blocks.get(6).text());
        assertEquals("架构图", blocks.get(7).text());
        // YAML 头信息不计入正文
        assertTrue(blocks.stream().noneMatch(b -> b.text() != null && b.text().contains("tags")));
    }

    @Test
    void markdownOrderedListAndGbkEncoding() {
        String md = "## 步骤\n\n3. 安装\n4. 启动\n";
        List<Block> blocks = new MarkdownParser().parse(md.getBytes(Charset.forName("GB18030")));
        assertEquals("步骤", blocks.get(0).text());
        assertEquals(2, blocks.get(0).level());
        assertEquals("3. 安装\n4. 启动", blocks.get(1).text());
    }
}
