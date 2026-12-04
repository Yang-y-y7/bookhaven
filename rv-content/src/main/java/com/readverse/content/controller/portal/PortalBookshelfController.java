package com.readverse.content.controller.portal;

import com.readverse.common.result.R;
import com.readverse.content.dto.BookshelfRequest;
import com.readverse.content.service.ReadingService;
import com.readverse.content.vo.BookshelfItemVO;
import com.readverse.framework.security.SecurityUtils;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 书架接口：查看 / 加入 / 移出（登录用户）。
 */
@RestController
@RequestMapping("/api/portal/bookshelf")
@RequiredArgsConstructor
public class PortalBookshelfController {

    private final ReadingService readingService;

    /** 书架列表：按最近阅读时间倒序，附书籍卡片与最后阅读章节。 */
    @GetMapping
    public R<List<BookshelfItemVO>> list() {
        return R.ok(readingService.bookshelf(SecurityUtils.requireUserId()));
    }

    /** 加入书架：已存在时幂等返回成功，重复点击不报错。 */
    @PostMapping
    public R<Void> add(@Valid @RequestBody BookshelfRequest request) {
        // 仅校验书籍上架状态，重复加入由 Service 层查重静默处理
        readingService.add(SecurityUtils.requireUserId(), request.bookId());
        return R.ok();
    }

    /** 移出书架：按 (userId, bookId) 删除，未收藏时删除 0 行也返回成功。 */
    @DeleteMapping("/{bookId}")
    public R<Void> remove(@PathVariable Long bookId) {
        readingService.remove(SecurityUtils.requireUserId(), bookId);
        return R.ok();
    }
}
