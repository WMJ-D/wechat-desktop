package com.zhibo.wechat.common;

import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.NoHandlerFoundException;

import java.util.stream.Collectors;

/**
 * 全局异常处理器：用户提示与内部异常详情分离。
 * <p>用户可读 message 面向前端；完整堆栈仅记录在服务端日志。</p>
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** 业务异常（已携带用户可读提示） */
    @ExceptionHandler(BizException.class)
    public Result<Object> handleBiz(BizException e) {
        log.warn("业务异常 code={}, msg={}", e.getCode(), e.getMessage());
        return Result.fail(e.getCode(), e.getMessage(), e.getData());
    }

    /** Bean Validation：@RequestBody @Valid 失败 */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public Result<Object> handleValid(MethodArgumentNotValidException e) {
        String msg = e.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining("；"));
        return Result.fail(ErrorCode.PARAM_ERROR.getCode(),
                msg.isBlank() ? ErrorCode.PARAM_ERROR.getMessage() : msg);
    }

    /** Bean Validation：表单绑定失败 */
    @ExceptionHandler(BindException.class)
    public Result<Object> handleBind(BindException e) {
        String msg = e.getBindingResult().getFieldErrors().stream()
                .map(FieldError::getDefaultMessage)
                .collect(Collectors.joining("；"));
        return Result.fail(ErrorCode.PARAM_ERROR.getCode(),
                msg.isBlank() ? ErrorCode.PARAM_ERROR.getMessage() : msg);
    }

    /** Bean Validation：@RequestParam / @PathVariable 校验失败 */
    @ExceptionHandler(ConstraintViolationException.class)
    public Result<Object> handleConstraint(ConstraintViolationException e) {
        String msg = e.getConstraintViolations().stream()
                .map(v -> v.getMessage())
                .collect(Collectors.joining("；"));
        return Result.fail(ErrorCode.PARAM_ERROR.getCode(),
                msg.isBlank() ? ErrorCode.PARAM_ERROR.getMessage() : msg);
    }

    @ExceptionHandler({
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class
    })
    public Result<Object> handleBadRequest(Exception e) {
        log.warn("参数解析失败: {}", e.getMessage());
        return Result.fail(ErrorCode.PARAM_ERROR);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public Result<Object> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return Result.fail(405, "请求方法不支持");
    }

    @ExceptionHandler(NoHandlerFoundException.class)
    public Result<Object> handleNotFound(NoHandlerFoundException e) {
        return Result.fail(ErrorCode.NOT_FOUND);
    }

    /** 数据库唯一约束冲突 */
    @ExceptionHandler(DuplicateKeyException.class)
    public Result<Object> handleDuplicate(DuplicateKeyException e) {
        log.warn("唯一约束冲突: {}", e.getMessage());
        return Result.fail(ErrorCode.PARAM_ERROR.getCode(), "数据已存在");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public Result<Object> handleUploadTooLarge(MaxUploadSizeExceededException e) {
        return Result.fail(ErrorCode.CLOUD_FILE_TOO_LARGE);
    }

    /** 兜底异常：完整堆栈入日志，对用户只暴露通用提示 */
    @ExceptionHandler(Exception.class)
    public Result<Object> handleUnknown(Exception e) {
        log.error("服务器内部错误", e);
        return Result.fail(ErrorCode.SYSTEM_ERROR);
    }
}