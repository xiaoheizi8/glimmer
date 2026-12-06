package cn.yzfy.glimmerserver.common.exception;

import cn.yzfy.glimmerserver.common.api.R;
import cn.yzfy.glimmerserver.common.util.JsonUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.io.IOException;

/**
 * 全局异常 -> 统一响应。BizException 保留业务码；参数校验 400；其余 500 且不泄露堆栈。
 * <p>
 * 直接写 response 而非返回 ResponseEntity：SSE 端点（Accept: text/event-stream）下
 * 内容协商会把 JSON body 判成 NotAcceptable -> 500，绕过协商保证 401/403 等语义码可见。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BizException.class)
    public void biz(BizException e, HttpServletRequest req, HttpServletResponse res) throws IOException {
        log.debug("biz error: {}", e.getMessage());
        write(res, e.getErrorCode().getHttpStatus(), R.fail(e.getErrorCode().getCode(), e.getMessage()));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, BindException.class})
    public void valid(Exception e, HttpServletRequest req, HttpServletResponse res) throws IOException {
        String msg = ErrorCode.PARAM_ERROR.getMsg();
        if (e instanceof BindException be && be.getBindingResult().getFieldError() != null) {
            msg = be.getBindingResult().getFieldError().getField() + " 不合法";
        }
        write(res, 400, R.fail(ErrorCode.PARAM_ERROR.getCode(), msg));
    }

    @ExceptionHandler(Exception.class)
    public void other(Exception e, HttpServletRequest req, HttpServletResponse res) throws IOException {
        log.error("unhandled error", e);
        write(res, 500, R.fail(ErrorCode.SYSTEM_ERROR.getCode(), ErrorCode.SYSTEM_ERROR.getMsg()));
    }

    private void write(HttpServletResponse res, int status, R<Void> body) throws IOException {
        if (res.isCommitted()) {
            return; // SSE 已下发过 meta/delta 帧，只能由流内 error 事件兜底
        }
        res.setStatus(status);
        res.setContentType("application/json;charset=UTF-8");
        res.getWriter().write(JsonUtils.toJson(body));
    }
}
