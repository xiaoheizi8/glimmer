package cn.yzfy.glimmerserver.common.exception;

import lombok.Getter;

/**
 * 业务异常：service 层统一以本异常表达可预期失败，由 GlobalExceptionHandler 转 R。
 */
@Getter
public class BizException extends RuntimeException {

    private final ErrorCode errorCode;

    public BizException(ErrorCode errorCode) {
        super(errorCode.getMsg());
        this.errorCode = errorCode;
    }

    public BizException(ErrorCode errorCode, String msg) {
        super(msg);
        this.errorCode = errorCode;
    }

    public static BizException of(ErrorCode code) {
        return new BizException(code);
    }
}
