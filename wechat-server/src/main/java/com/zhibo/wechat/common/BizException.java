package com.zhibo.wechat.common;

import lombok.Getter;

import java.io.Serial;

/**
 * 业务异常：由全局异常处理器拦截，转为统一 Result 响应。
 */
@Getter
public class BizException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final int code;
    private final transient Object data;

    public BizException(ErrorCode errorCode) {
        super(errorCode.getMessage());
        this.code = errorCode.getCode();
        this.data = null;
    }

    public BizException(ErrorCode errorCode, String overrideMessage) {
        super(overrideMessage);
        this.code = errorCode.getCode();
        this.data = null;
    }

    public BizException(ErrorCode errorCode, Object data) {
        super(errorCode.getMessage());
        this.code = errorCode.getCode();
        this.data = data;
    }

    public BizException(int code, String message) {
        super(message);
        this.code = code;
        this.data = null;
    }
}