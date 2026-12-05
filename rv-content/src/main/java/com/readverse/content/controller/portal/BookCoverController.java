package com.readverse.content.controller.portal;

import com.readverse.content.entity.ContentAuthor;
import com.readverse.content.entity.ContentBook;
import com.readverse.content.mapper.ContentAuthorMapper;
import com.readverse.content.mapper.ContentBookMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * 动态 SVG 封面生成接口：按书籍 ID 从预设色板取色，确定性生成封面图，
 * 演示项目不依赖任何外部图片资源；响应带 7 天浏览器缓存头。
 */
@RestController
@RequestMapping("/api/portal/books")
@RequiredArgsConstructor
public class BookCoverController {

    private final ContentBookMapper bookMapper;
    private final ContentAuthorMapper authorMapper;

    /** 暖纸书房色板：墨纸/烟赭/苔绿/陈棕/黛蓝/绛红——均为低饱和书房色，无紫蓝 AI 俗套。 */
    private static final String[][] PALETTES = {
            {"#2e2a26", "#57514a", "#f1e4d4"},
            {"#7d4630", "#b5795c", "#f8ead9"},
            {"#233b34", "#587c6b", "#eaf0e2"},
            {"#4a3423", "#8a6a48", "#f6ecd9"},
            {"#31404d", "#6a8194", "#e9eef2"},
            {"#5c3a3a", "#9c6b62", "#f4e6de"}
    };

    /** 动态封面输出：确定性 SVG 生成，同一本书永远拿到同一张封面。 */
    @GetMapping(value = "/{id}/cover", produces = "image/svg+xml")
    public ResponseEntity<String> cover(@PathVariable Long id) {
        ContentBook book = bookMapper.selectById(id);
        if (book == null) {
            // 书不存在直接 404，浏览器缓存层也会缓存该空响应
            return ResponseEntity.notFound().build();
        }
        ContentAuthor author = authorMapper.selectById(book.getAuthorId());
        String svg = svg(book, author == null ? "佚名" : author.getName());
        return ResponseEntity.ok()
                .contentType(new MediaType("image", "svg+xml", StandardCharsets.UTF_8))
                // 7 天强缓存：封面内容不变（确定性生成），CDN/浏览器可放心缓存
                .cacheControl(CacheControl.maxAge(7, TimeUnit.DAYS).cachePublic())
                .body(svg);
    }

    /**
     * SVG 组装：暖纸书房封面构图——书脊 + 半调网点 + 细框 + 宋体书名 + 「书港」朱印。
     * 按书籍 ID 从色板取色（取模保证确定性），标题转义后分行排版。
     */
    private String svg(ContentBook book, String author) {
        // floorMod 取模选色板：ID 相同必选同一套色，重复请求结果一致
        String[] palette = PALETTES[(int) Math.floorMod(book.getId(), PALETTES.length)];
        String dark = palette[0];
        String mid = palette[1];
        String paper = palette[2];
        String title = escape(book.getTitle());
        String authorText = escape(author);
        String[] lines = splitTitle(title);
        String line1 = lines[0];
        String line2 = lines.length > 1 ? lines[1] : "";
        return """
                <svg xmlns="http://www.w3.org/2000/svg" width="300" height="420" viewBox="0 0 300 420">
                  <defs>
                    <linearGradient id="bg" x1="0" y1="0" x2="0" y2="1">
                      <stop offset="0" stop-color="%s"/>
                      <stop offset="1" stop-color="%s"/>
                    </linearGradient>
                    <linearGradient id="fade" x1="0" y1="0" x2="1" y2="0">
                      <stop offset="0" stop-color="#ffffff"/>
                      <stop offset="1" stop-color="#000000"/>
                    </linearGradient>
                    <mask id="dotmask"><rect x="140" y="0" width="160" height="230" fill="url(#fade)"/></mask>
                    <pattern id="dots" width="9" height="9" patternUnits="userSpaceOnUse">
                      <circle cx="2" cy="2" r="1.2" fill="%s" opacity="0.3"/>
                    </pattern>
                  </defs>
                  <rect width="300" height="420" fill="url(#bg)"/>
                  <rect x="140" y="0" width="160" height="230" fill="url(#dots)" mask="url(#dotmask)"/>
                  <rect x="0" y="0" width="10" height="420" fill="#000000" opacity="0.22"/>
                  <rect x="10" y="0" width="2" height="420" fill="#ffffff" opacity="0.1"/>
                  <rect x="22" y="22" width="256" height="376" fill="none" stroke="%s" stroke-opacity="0.3"/>
                  <text x="40" y="52" fill="%s" opacity="0.66" font-size="10" letter-spacing="3" font-family="Songti SC, SimSun, serif">书港文库</text>
                  <line x1="40" y1="66" x2="120" y2="66" stroke="%s" stroke-opacity="0.75" stroke-width="2"/>
                  <text x="40" y="150" fill="%s" font-size="30" font-family="Songti SC, SimSun, serif">%s</text>
                  <text x="40" y="192" fill="%s" font-size="30" font-family="Songti SC, SimSun, serif">%s</text>
                  <text x="40" y="316" fill="%s" opacity="0.85" font-size="13" font-family="Songti SC, SimSun, serif">%s 著</text>
                  <g>
                    <rect x="234" y="344" width="36" height="36" rx="3" fill="#a44a35"/>
                    <text x="252" y="360" text-anchor="middle" fill="#f6ebe4" font-size="12" font-family="Songti SC, SimSun, serif">书</text>
                    <text x="252" y="375" text-anchor="middle" fill="#f6ebe4" font-size="12" font-family="Songti SC, SimSun, serif">港</text>
                  </g>
                </svg>
                """.formatted(dark, mid, paper, paper, paper, paper, paper, line1,
                paper, line2, paper, authorText);
    }

    /** 标题拆两行：单行最多 7 字，超长截到 14 字，避免溢出画布。 */
    private String[] splitTitle(String title) {
        if (title.length() <= 7) {
            return new String[]{title, ""};
        }
        return new String[]{title.substring(0, 7), title.substring(7, Math.min(14, title.length()))};
    }

    /** XML 实体转义：书名/作者名含特殊字符时防止 SVG 结构被注入破坏。 */
    private String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }
}
