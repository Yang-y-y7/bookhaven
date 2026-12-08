// 内容安全组件包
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

    // 匹配步进中允许跳过的干扰符白名单（对抗"敏.感.词"式变体插入）；不可变集合，无并发写风险
    private static final Set<Character> SEPARATORS = Set.of('·', '*', '.', '-', ' ');

    // 词树根节点（所有词共享前缀路径）
    private final Node root = new Node();

    /** 构建时逐词归一化后插入词树，一次性完成、构建后只读。 */
    public SensitiveWordFilter(Collection<String> words) {
        // 遍历词库
        for (String word : words) {
            // 归一化后插入（大小写/全角统一）
            insert(normalize(word));
        }
    }

    /** 返回文本命中的敏感词列表（同一位置取最长匹配，命中词去重）。 */
    public List<String> match(String text) {
        // 命中结果容器（按发现顺序）
        List<String> hits = new ArrayList<>();
        // 空文本守卫：直接返回空列表
        if (text == null || text.isEmpty()) {
            return hits;
        }
        // 先归一化再匹配，保证大小写/全角变体都能命中同一棵词树
        String normalized = normalize(text);
        // 缓存长度避免循环内重复计算
        int length = normalized.length();
        // 以每个字符为起点沿词树向下尝试匹配
        for (int i = 0; i < length; i++) {
            // 取首字符对应的词树分支
            Node start = root.children.get(normalized.charAt(i));
            // 起始字符不在词树首层：不可能有词从这里开始，直接跳过
            if (start == null) {
                continue;
            }
            // 当前扫描节点（从首字符节点起步）
            Node current = start;
            // deepest 记录当前起点下命中的最长词节点（而非首个命中即停）；单字词命中时初始化
            Node deepest = current.word != null ? current : null;
            // 最长命中结束下标（-1 表示未命中）
            int deepestEnd = deepest != null ? i : -1;
            // 内层指针：从起点下一个字符开始
            int j = i + 1;
            while (j < length) {
                // 当前待匹配字符
                char c = normalized.charAt(j);
                if (SEPARATORS.contains(c)) {
                    // 干扰符：向后跳过连续分隔符，若其后字符仍在当前分支上则穿越继续匹配
                    // 向前探查指针
                    int lookahead = j + 1;
                    while (lookahead < length && SEPARATORS.contains(normalized.charAt(lookahead))) {
                        // 探查指针前移
                        lookahead++;
                    }
                    // 干扰符后的字符在当前分支上有后继：只前进一个干扰符，保留后续字符继续参与匹配
                    if (lookahead < length && current.children.containsKey(normalized.charAt(lookahead))) {
                        j++;
                        continue;
                    }
                    // 干扰符后接不上词树分支：本起点匹配到此为止
                    break;
                }
                // 取当前字符对应的后继节点
                Node next = current.children.get(c);
                // 无后继节点：本起点匹配结束
                if (next == null) {
                    break;
                }
                // 推进当前节点
                current = next;
                // 沿途每遇到一个词终止节点就更新最长命中
                if (current.word != null) {
                    deepest = current;
                    deepestEnd = j;
                }
                // 内层指针前移
                j++;
            }
            // 同一位置只保留最长匹配词，且整篇文本内命中词去重
            if (deepest != null && !hits.contains(deepest.word)) {
                hits.add(deepest.word);
            }
            // 主循环跳到最长命中末尾，避免命中词内部的字符重复作为起点扫描
            if (deepestEnd >= 0) {
                // for 的 i++ 会从区间后一位继续
                i = deepestEnd;
            }
        }
        // 返回去重后的命中词列表
        return hits;
    }

    // 把单个词插入词树
    private void insert(String word) {
        // 空词守卫：忽略空词
        if (word == null || word.isEmpty()) {
            return;
        }
        // 从根节点开始
        Node current = root;
        for (int i = 0; i < word.length(); i++) {
            // 逐字符建链：无节点则新建，有则复用
            current = current.children.computeIfAbsent(word.charAt(i), c -> new Node());
        }
        // 末节点标记为词尾，保存归一化后的原词
        current.word = word;
    }

    /** 归一化：小写 + 全角转半角（全角标点/字母数字映射到 ASCII 区，空格全角映射半角）。 */
    private static String normalize(String text) {
        // 空值守卫：返回空串
        if (text == null) {
            return "";
        }
        // 预分配容量，避免反复扩容
        StringBuilder builder = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            // 当前字符
            char c = text.charAt(i);
            if (c >= 0xFF01 && c <= 0xFF5E) {
                // 全角 ASCII 区间：偏移映射到半角 ASCII
                c = (char) (c - 0xFEE0);
            } else if (c == 0x3000) {
                // 全角空格映射到半角空格
                c = ' ';
            }
            // 统一转小写后追加
            builder.append(Character.toLowerCase(c));
        }
        // 返回归一化文本
        return builder.toString();
    }

    /** DFA 节点：children 为后续字符转移表，word 非空表示该节点是词终止节点。 */
    private static final class Node {
        // 字符 → 子节点转移表
        private final Map<Character, Node> children = new HashMap<>();
        // 非空时表示本节点是词尾，值为归一化后的敏感词
        private String word;
    }
}
