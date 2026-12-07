package com.zyh.kbqa.document.parser;

import java.util.*;
import java.util.regex.Pattern;

/**
 * 没有使用 Word 标题样式的文档，常用“加粗 / 加大字号”的短段落充当标题。
 * 规则：正文字号取全文出现最多的字号；长度不超过 40 字、不以句末标点结尾，
 * 且字号大于正文或整段加粗的段落视为标题；字号越大级别越高。
 */
final class HeadingHeuristic {

    private static final int MAX_HEADING_LENGTH = 40;
    private static final Pattern SENTENCE_END = Pattern.compile("[。；，、：:;,.!?！？]$");

    /** 一个段落的排版特征。fontSize 以半磅为单位，0 表示未知。 */
    record Para(String text, int fontSize, boolean allBold, int styleLevel) {
    }

    private HeadingHeuristic() {
    }

    /** 返回每个段落的标题级别，0 表示正文。已有样式级别的段落直接采用样式级别。 */
    static int[] levels(List<Para> paras) {
        int[] result = new int[paras.size()];
        boolean anyStyled = paras.stream().anyMatch(p -> p.styleLevel() > 0);

        Map<Integer, Integer> weight = new HashMap<>();
        for (Para p : paras) {
            if (p.fontSize() > 0) {
                weight.merge(p.fontSize(), p.text().length(), Integer::sum);
            }
        }
        int bodySize = weight.entrySet().stream().max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey).orElse(0);

        TreeSet<Integer> headingSizes = new TreeSet<>(Comparator.reverseOrder());
        boolean[] candidate = new boolean[paras.size()];
        for (int i = 0; i < paras.size(); i++) {
            Para p = paras.get(i);
            if (p.styleLevel() > 0) {
                result[i] = p.styleLevel();
                continue;
            }
            // 文档已经用了标题样式时，不再猜测，避免把加粗强调误判为标题
            if (anyStyled || !looksLikeHeading(p, bodySize)) {
                continue;
            }
            candidate[i] = true;
            headingSizes.add(Math.max(p.fontSize(), bodySize));
        }
        List<Integer> ranks = new ArrayList<>(headingSizes);
        for (int i = 0; i < paras.size(); i++) {
            if (candidate[i]) {
                int size = Math.max(paras.get(i).fontSize(), bodySize);
                result[i] = Math.min(ranks.indexOf(size) + 1, 6);
            }
        }
        return result;
    }

    private static boolean looksLikeHeading(Para p, int bodySize) {
        String t = p.text();
        if (t.length() > MAX_HEADING_LENGTH || SENTENCE_END.matcher(t).find()) {
            return false;
        }
        boolean bigger = bodySize > 0 && p.fontSize() > bodySize;
        return bigger || p.allBold();
    }
}
