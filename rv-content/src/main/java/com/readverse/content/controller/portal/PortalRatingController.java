package com.readverse.content.controller.portal;

import com.readverse.common.result.R;
import com.readverse.content.dto.RatingRequest;
import com.readverse.content.service.RatingService;
import com.readverse.content.vo.RatingSummaryVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 评分接口：打分与评分概览。
 */
@RestController
@RequestMapping("/api/portal/ratings")
@RequiredArgsConstructor
public class PortalRatingController {

    private final RatingService ratingService;

    /** 打分/改分：一人一书一条可覆盖，改分后持分布式锁重算均分。 */
    @PostMapping("/{bookId}")
    public R<RatingSummaryVO> rate(@PathVariable Long bookId, @Valid @RequestBody RatingRequest request) {
        // score 分值范围校验由 RatingRequest 上的 JSR-303 注解保证
        return R.ok(ratingService.rate(bookId, request.score()));
    }
}
