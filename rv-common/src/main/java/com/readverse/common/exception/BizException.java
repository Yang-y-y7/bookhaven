package com.readverse.common.exception;

import lombok.Getter;

/**
 * 业务异常：携带业务错误码（对应 {@link ErrorCode}），由全局异常处理器
 * 统一翻译为 R 结构 JSON + HTTP 状态码。业务代码随时抛出，无需关心协议细节。
 */
@Getter
public class BizException extends RuntimeException {

    /** 业务错误码，非 HTTP 状态码 */
    private final int code;

    /** 仅消息的快捷构造，默认使用 BUSINESS_ERROR 错误码。 */
    public BizException(String message) {
        super(message);
        this.code = ErrorCode.BUSINESS_ERROR.getCode();
    }

    public BizException(ErrorCode errorCode) {
        super(errorCode.getMessage());
        this.code = errorCode.getCode();
    }

    public BizException(ErrorCode errorCode, String message) {
        super(message);
        this.code = errorCode.getCode();
    }

    public BizException(int code, String message) {
        super(message);
        this.code = code;
    }
}
