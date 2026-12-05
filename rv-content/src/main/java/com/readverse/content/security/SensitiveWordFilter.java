package com.readverse.content.security;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 敏感词 DFA 扫描器：词库构建一次、match 只读无状态。
 * 词库热更新时由持有方整体替换实例，保证并发读安全。
 * 匹配语义：最长匹配 + 命中去重 + 小写/全角归一化 + 白名单干扰符跳过。
 */
public final class SensitiveWordFilter {

    /** 匹配步进中允许跳过的干扰符白名单（对抗"敏.感.词"式变体插入）。 */
    private static final Set<Character> SEPARATORS = Set.of('·', '*', '.', '-', ' ');

    private final Node root = new Node();

    public SensitiveWordFilter(Collection<String> words) {
        for (String word : words) {
            insert(normalize(word));
        }
    }

    /** 返回文本命中的敏感词列表（同一位置取最长匹配，命中词去重）。 */
    public List<String> match(String text) {
        List<String> hits = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return hits;
        }
        String normalized = normalize(text);
        int length = normalized.length();
        for (int i = 0; i < length; i++) {
            Node start = root.children.get(normalized.charAt(i));
            if (start == null) {
                continue;
            }
            Node current = start;
            Node deepest = current.word != null ? current : null;
            int deepestEnd = deepest != null ? i : -1;
            int j = i + 1;
            while (j < length) {
                char c = normalized.charAt(j);
                if (SEPARATORS.contains(c)) {
                    int lookahead = j + 1;
                    while (lookahead < length && SEPARATORS.contains(normalized.charAt(lookahead))) {
                        lookahead++;
                    }
                    if (lookahead < length && current.children.containsKey(normalized.charAt(lookahead))) {
                        j++;
                        continue;
                    }
                    break;
                }
                Node next = current.children.get(c);
                if (next == null) {
                    break;
                }
                current = next;
                if (current.word != null) {
                    deepest = current;
                    deepestEnd = j;
                }
                j++;
            }
            if (deepest != null && !hits.contains(deepest.word)) {
                hits.add(deepest.word);
            }
            if (deepestEnd >= 0) {
                i = deepestEnd;
            }
        }
        return hits;
    }

    private void insert(String word) {
        if (word == null || word.isEmpty()) {
            return;
        }
        Node current = root;
        for (int i = 0; i < word.length(); i++) {
            current = current.children.computeIfAbsent(word.charAt(i), c -> new Node());
        }
        current.word = word;
    }

    /** 归一化：小写 + 全角转半角（全角标点/字母数字映射到 ASCII 区，空格全角映射半角）。 */
    private static String normalize(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 0xFF01 && c <= 0xFF5E) {
                c = (char) (c - 0xFEE0);
            } else if (c == 0x3000) {
                c = ' ';
            }
            builder.append(Character.toLowerCase(c));
        }
        return builder.toString();
    }

    /** DFA 节点：children 为后续字符转移表，word 非空表示该节点是词终止节点。 */
    private static final class Node {
        private final Map<Character, Node> children = new HashMap<>();
        private String word;
    }
}
