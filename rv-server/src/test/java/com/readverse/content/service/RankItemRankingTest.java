package com.readverse.content.service;

import com.readverse.content.constant.BookStatus;
import com.readverse.content.entity.ContentBook;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 榜单候选的名次编排：下架与「书已不存在」必须被跳过，且名次不留空洞。
 *
 * <p>为什么抽成纯函数测：这段逻辑原本埋在只接受 Redis 元组的私有方法里，
 * 测试库里没有 Redis，因此「下架书是否漏过滤」「跳过之后名次是否断号」两个行为
 * 从来没有被任何用例覆盖过（正是线上会出现的 P4 缺口）。
 */
class RankItemRankingTest {

    @Test
    void offShelfAndMissingBooksAreSkippedWithoutLeavingRankGaps() {
        List<RankService.RankCandidate> ordered = List.of(
                new RankService.RankCandidate(10L, 90),
                new RankService.RankCandidate(20L, 80),
                new RankService.RankCandidate(30L, 70),
                new RankService.RankCandidate(40L, 60));

        Map<Long, ContentBook> books = new HashMap<>();
        books.put(10L, book(10L, BookStatus.ON_SHELF));
        books.put(20L, book(20L, BookStatus.OFF_SHELF));
        books.put(40L, book(40L, BookStatus.ON_SHELF));

        List<RankService.RankedItem> ranked = RankService.rank(ordered, books);

        assertThat(ranked).extracting(RankService.RankedItem::rank).containsExactly(1, 2);
        assertThat(ranked).extracting(RankService.RankedItem::bookId).containsExactly(10L, 40L);
        assertThat(ranked).extracting(RankService.RankedItem::score).containsExactly(90.0, 60.0);
    }

    @Test
    void emptyCandidatesYieldEmptyBoard() {
        assertThat(RankService.rank(List.of(), Map.of())).isEmpty();
    }

    private ContentBook book(Long id, String status) {
        ContentBook book = new ContentBook();
        book.setId(id);
        book.setStatus(status);
        return book;
    }
}
