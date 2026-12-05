package com.readverse.common.exception;

import lombok.Getter;

/**
 * 全局错误码枚举：业务码采用分段设计——
 * 4xxxx 为客户端侧错误（400 参数 / 401 认证 / 403 权限 / 404 资源 / 409 冲突 / 429 限流），
 * 50000 为服务端内部错误，6xxxx 为具体业务错误（章节锁定、积分不足等）。
 * 全局异常处理器按码段映射 HTTP 状态码。
 */
@Getter
public enum ErrorCode {
    /** 成功 */
    SUCCESS(0, "ok"),
    /** 请求参数不合法 */
    BAD_REQUEST(40000, "请求参数不合法"),
    /** 未登录或登录已过期 */
    UNAUTHORIZED(40100, "未登录或登录已过期"),
    /** 用户名或密码错误（与 UNAUTHORIZED 分开，便于前端区分提示） */
    INVALID_CREDENTIALS(40101, "用户名或密码错误"),
    /** 已登录但权限不足 */
    FORBIDDEN(40300, "没有权限执行该操作"),
    /** 资源不存在 */
    NOT_FOUND(40400, "资源不存在"),
    /** 数据冲突（如唯一键重复） */
    CONFLICT(40900, "数据冲突"),
    /** 触发限流（42901 会被异常处理器映射为 HTTP 429） */
    TOO_MANY_REQUESTS(42901, "请求过于频繁，请稍后再试"),
    /** 服务端内部错误 */
    INTERNAL_ERROR(50000, "系统繁忙，请稍后再试"),
    /** 通用业务失败 */
    BUSINESS_ERROR(60000, "业务处理失败"),
    /** VIP/付费章节未解锁 */
    CHAPTER_LOCKED(60001, "本章节需要解锁后阅读"),
    /** 积分账户余额不足 */
    POINTS_NOT_ENOUGH(60002, "积分不足"),
    /** 当日重复签到 */
    SIGN_IN_DUPLICATED(60003, "今天已经签到过了"),
    /** 兑换商品库存不足 */
    EXCHANGE_OUT_OF_STOCK(60004, "商品库存不足"),
    /** 审核动作与当前状态不匹配（如对非待复核章节执行复核） */
    AUDIT_STATE_ILLEGAL(60005, "当前状态不允许该审核操作"),
    /** 内容命中敏感词（评论/书籍元数据拒绝场景，文案通用化不透出命中词） */
    SENSITIVE_WORD_HIT(60006, "内容包含敏感词，无法发布");

    private final int code;
    private final String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }
}
