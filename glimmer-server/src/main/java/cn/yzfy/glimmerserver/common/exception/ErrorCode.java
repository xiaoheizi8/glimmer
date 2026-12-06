package cn.yzfy.glimmerserver.common.exception;

import lombok.Getter;

/**
 * 业务错误码。1xxx 认证域，2xxx 会话/聊天域，5xxx 系统域；HTTP 状态用 httpStatus 表达。
 */
@Getter
public enum ErrorCode {

    PARAM_ERROR(400, 1, "参数不合法"),
    UNAUTHORIZED(401, 1000, "未登录或登录已过期"),
    FORBIDDEN(403, 1001, "无权访问"),
    NOT_FOUND(404, 1002, "资源不存在"),

    CODE_INVALID(400, 1010, "验证码错误或已过期"),
    CODE_TOO_FREQUENT(429, 1011, "验证码发送过于频繁"),
    EMAIL_EXISTS(400, 1012, "该邮箱已注册"),
    LOGIN_FAILED(401, 1013, "邮箱或密码错误"),
    USER_DISABLED(403, 1014, "账号已注销"),
    TOKEN_INVALID(401, 1015, "凭证无效"),

    MODERATION_REJECTED(403, 2010, "内容不适宜，换个说法试试"),
    CONVERSATION_NOT_FOUND(404, 2011, "会话不存在"),
    LLM_UNAVAILABLE(503, 2012, "模型服务暂不可用，稍后再试"),

    SYSTEM_ERROR(500, 5000, "系统繁忙，请稍后再试");

    private final int httpStatus;
    private final int code;
    private final String msg;

    ErrorCode(int httpStatus, int code, String msg) {
        this.httpStatus = httpStatus;
        this.code = code;
        this.msg = msg;
    }
}
