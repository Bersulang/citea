package com.zyh.kbqa.document.parser;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TextCleaner {

    private static final Pattern CONTROL = Pattern.compile("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F\\u00A0\\u3000]");
    private static final Pattern SPACES = Pattern.compile("[ \\t]+");
    private static final Pattern STYLE_LEVEL = Pattern.compile("(?i)^(heading|标题)\\s*([1-9])$");

    private TextCleaner() {
    }

    /** 去掉控制字符、合并连续空格、去掉首尾空白。 */
    static String clean(String s) {
        if (s == null) {
            return "";
        }
        String t = CONTROL.matcher(s).replaceAll(" ");
        t = t.replace("\r\n", "\n").replace('\r', '\n');
        t = SPACES.matcher(t).replaceAll(" ");
        return t.strip();
    }

    /** 从样式名识别标题级别，如 "heading 2"、"标题 1"、"Title"。识别不到返回 0。 */
    static int headingLevelFromStyle(String styleName) {
        if (styleName == null) {
            return 0;
        }
        String name = styleName.strip();
        if (name.equalsIgnoreCase("title") || name.equals("标题")) {
            return 1;
        }
        Matcher m = STYLE_LEVEL.matcher(name);
        if (m.matches()) {
            return Math.min(Integer.parseInt(m.group(2)), 6);
        }
        return 0;
    }
}
