package com.readverse.common.result;

import java.util.UUID;

/**
 * 统一 API 响应体：code=0 表示成功，非 0 对应 {@link com.readverse.common.exception.ErrorCode}；
 * traceId 为响应级追踪 ID，前端反馈问题时可凭此定位日志。
 */
public record R<T>(int code, String message, T data, String traceId) {

    /** 成功响应（带数据）。 */
    public static <T> R<T> ok(T data) {
        return new R<>(0, "ok", data, newTraceId());
    }

    /** 成功响应（无数据）。 */
    public static <T> R<T> ok() {
        return ok(null);
    }

    /** 失败响应（错误码 + 自定义消息）。 */
    public static <T> R<T> fail(int code, String message) {
        return new R<>(code, message, null, newTraceId());
    }

    /** 失败响应（直接取错误码枚举）。 */
    public static <T> R<T> fail(com.readverse.common.exception.ErrorCode errorCode) {
        return new R<>(errorCode.getCode(), errorCode.getMessage(), null, newTraceId());
    }

    private static String newTraceId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }
}
