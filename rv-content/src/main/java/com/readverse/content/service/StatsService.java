// 内容域服务包
package com.readverse.content.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.readverse.content.entity.ContentBook;
import com.readverse.content.entity.ReaderReadRecord;
import com.readverse.content.mapper.ContentBookMapper;
import com.readverse.content.mapper.ContentChapterMapper;
import com.readverse.content.mapper.ReaderReadRecordMapper;
import com.readverse.content.vo.DashboardSummaryVO;
import com.readverse.content.vo.TrendPointVO;
import com.readverse.system.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 运营统计服务：看板汇总（书籍 / 章节 / 用户 / 今日阅读）与近 N 天书籍、阅读趋势（按日分组补零）。
 */
@Service
@RequiredArgsConstructor
public class StatsService {

    // 查书籍总数与新增趋势
    private final ContentBookMapper bookMapper;
    // 查章节总数
    private final ContentChapterMapper chapterMapper;
    // 查用户总数
    private final SysUserMapper userMapper;
    // 查阅读记录与活跃趋势
    private final ReaderReadRecordMapper readRecordMapper;

    /** 看板汇总卡片：书籍/章节/用户总数 + 今日活跃阅读（按记录更新时间判断）。 */
    public DashboardSummaryVO summary() {
        // 三类全量 count 直接 selectCount(null)，量级可控不走缓存
        long books = count(bookMapper.selectCount(null));
        long chapters = count(chapterMapper.selectCount(null));
        long users = count(userMapper.selectCount(null));
        // 今日阅读量：更新时间在今天 0 点之后的进度记录数（一次阅读即触发 upsert）
        Long todayReads = readRecordMapper.selectCount(Wrappers.<ReaderReadRecord>lambdaQuery()
                .ge(ReaderReadRecord::getUpdateTime, LocalDate.now().atStartOfDay()));
        // 末两位为占位字段，传 0
        return new DashboardSummaryVO(books, chapters, users, todayReads == null ? 0 : todayReads, 0, 0);
    }

    /** 书籍增长趋势：近 N 天每日新增书籍数（缺数据的天补零）。 */
    public List<TrendPointVO> bookTrend(int days) {
        // 入参夹到 [1,30]，防止恶意大区间查询拖库
        int size = Math.min(30, Math.max(1, days));
        // 区间起始日（含今天共 size 天）
        LocalDate start = LocalDate.now().minusDays(size - 1L);
        // 只取区间内书籍，内存按创建日分组计数
        List<ContentBook> books = bookMapper.selectList(Wrappers.<ContentBook>lambdaQuery()
                .ge(ContentBook::getCreateTime, start.atStartOfDay()));
        // 按创建日期分组计数：过滤创建时间为空的脏数据
        Map<LocalDate, Long> grouped = books.stream()
                .filter(b -> b.getCreateTime() != null)
                .collect(Collectors.groupingBy(b -> b.getCreateTime().toLocalDate(), Collectors.counting()));
        // 补零后返回趋势点
        return fillDays(start, size, grouped);
    }

    /** 阅读活跃趋势：近 N 天每日阅读记录更新数（缺数据的天补零）。 */
    public List<TrendPointVO> readActivity(int days) {
        // 同样夹到 [1,30]
        int size = Math.min(30, Math.max(1, days));
        // 区间起始日
        LocalDate start = LocalDate.now().minusDays(size - 1L);
        // 查区间内更新过的阅读记录
        List<ReaderReadRecord> records = readRecordMapper.selectList(Wrappers.<ReaderReadRecord>lambdaQuery()
                .ge(ReaderReadRecord::getUpdateTime, start.atStartOfDay()));
        // 按更新日期分组计数：过滤更新时间为空的脏数据
        Map<LocalDate, Long> grouped = records.stream()
                .filter(r -> r.getUpdateTime() != null)
                .collect(Collectors.groupingBy(r -> r.getUpdateTime().toLocalDate(), Collectors.counting()));
        // 补零后返回趋势点
        return fillDays(start, size, grouped);
    }

    /** 补零：区间内每天都有数据点，没数据的天填 0，保证前端折线连续。 */
    private List<TrendPointVO> fillDays(LocalDate start, int size, Map<LocalDate, Long> grouped) {
        // 结果容器
        List<TrendPointVO> points = new ArrayList<>();
        // 逐天遍历区间
        for (int i = 0; i < size; i++) {
            // 当前日期
            LocalDate day = start.plusDays(i);
            // getOrDefault：该日无数据补 0
            points.add(new TrendPointVO(day.toString(), grouped.getOrDefault(day, 0L)));
        }
        // 返回连续趋势点
        return points;
    }

    // count 结果 null 兜底
    private long count(Long value) {
        // null → 0，否则原值
        return value == null ? 0 : value;
    }
}
