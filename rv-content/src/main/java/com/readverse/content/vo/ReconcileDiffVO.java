package com.readverse.content.vo;

import lombok.Data;

/**
 * 对账差异行：账户余额与流水求和的不一致项（Mapper 直接映射，不对门户暴露）。
 */
@Data
public class ReconcileDiffVO {
    /** 账户所属用户 */
    private Long userId;
    /** 账户当前余额（投影值） */
    private Integer balance;
    /** 流水变动额求和（事实值） */
    private Integer ledger;
}
