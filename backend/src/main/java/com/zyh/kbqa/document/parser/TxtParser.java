package com.zyh.kbqa.document.parser;

import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * .txt 解析：先按 UTF-8 严格解码，失败再试 GB18030；按空行切段。
 * 识别 Markdown 风格的 "# 标题" 以及 "第X章 / 第X节"。
 */
@Component
public class TxtParser implements DocumentParser {

    private static final Pattern MD_HEADING = Pattern.compile("^(#{1,6})\\s+(.+)$");
    private static final Pattern CHAPTER = Pattern.compile("^第[一二三四五六七八九十百零〇0-9]+章.{0,40}$");
    private static final Pattern SECTION = Pattern.compile("^第[一二三四五六七八九十百零〇0-9]+节.{0,40}$");
    private static final Pattern BLANK_LINES = Pattern.compile("\\n\\s*\\n");

    @Override
    public String fileType() {
        return "txt";
    }

    @Override
    public List<Block> parse(byte[] content) {
        String text = decode(content);
        text = text.replace("\r\n", "\n").replace('\r', '\n');
        List<Block> blocks = new ArrayList<>();
        for (String part : BLANK_LINES.split(text)) {
            // 段内单独成行的标题拆出来
            StringBuilder para = new StringBuilder();
            for (String line : part.split("\n")) {
                String l = TextCleaner.clean(line);
                if (l.isEmpty()) {
                    continue;
                }
                int level = headingLevel(l);
                if (level > 0) {
                    flush(para, blocks);
                    blocks.add(Block.heading(blocks.size(), level, stripMarks(l)));
                } else {
                    if (!para.isEmpty()) {
                        para.append('\n');
                    }
                    para.append(l);
                }
            }
            flush(para, blocks);
        }
        return blocks;
    }

    private static void flush(StringBuilder para, List<Block> blocks) {
        if (!para.isEmpty()) {
            blocks.add(Block.paragraph(blocks.size(), para.toString()));
            para.setLength(0);
        }
    }

    private static int headingLevel(String line) {
        Matcher m = MD_HEADING.matcher(line);
        if (m.matches()) {
            return m.group(1).length();
        }
        if (CHAPTER.matcher(line).matches()) {
            return 1;
        }
        if (SECTION.matcher(line).matches()) {
            return 2;
        }
        return 0;
    }

    private static String stripMarks(String line) {
        Matcher m = MD_HEADING.matcher(line);
        return m.matches() ? m.group(2).strip() : line;
    }

    static String decode(byte[] bytes) {
        int offset = 0;
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            offset = 3;
        }
        for (Charset cs : List.of(StandardCharsets.UTF_8, Charset.forName("GB18030"))) {
            try {
                return cs.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(bytes, offset, bytes.length - offset))
                        .toString();
            } catch (CharacterCodingException ignored) {
                // 尝试下一种编码
            }
        }
        throw new ParseException("无法识别文本编码，请将文件另存为 UTF-8 后重新上传");
    }
}
