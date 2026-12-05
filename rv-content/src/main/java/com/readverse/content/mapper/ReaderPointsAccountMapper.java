package com.readverse.content.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.readverse.content.entity.ReaderPointsAccount;
import com.readverse.content.vo.ReconcileDiffVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
/** ReaderPointsAccount 表 Mapper（MyBatis-Plus BaseMapper）。 */
public interface ReaderPointsAccountMapper extends BaseMapper<ReaderPointsAccount> {

    /**
     * 对账检出：一条聚合 SQL 找出"余额 ≠ 流水求和"的账户。
     *
     * <p>为什么用 SQL 而不是逐用户循环：旧实现是 O(账户数 × 每人流水数) 的 N+1 扫描，
     * 账户上万时一次对账要打几千次表。这里 LEFT JOIN + GROUP BY 一次算完，
     * 关联列 user_id 走 reader_points_log 的 idx_points_user_time 前缀。
     */
    @Select("""
            SELECT a.user_id, a.balance, COALESCE(SUM(l.change_amount), 0) AS ledger
            FROM reader_points_account a
            LEFT JOIN reader_points_log l ON l.user_id = a.user_id
            GROUP BY a.user_id, a.balance
            HAVING a.balance <> COALESCE(SUM(l.change_amount), 0)
            """)
    List<ReconcileDiffVO> selectDriftedAccounts();
}
