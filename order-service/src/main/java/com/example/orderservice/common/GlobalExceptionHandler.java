package com.example.orderservice.common;

import com.example.orderservice.order.IdempotencyConflictException;
import com.example.orderservice.order.InvalidIdempotencyKeyException;
import com.example.orderservice.order.OrderNotFoundException;
import com.example.orderservice.order.OrderStateException;
import com.example.orderservice.order.OrderVersionConflictException;
import com.example.orderservice.integration.CircuitOpenException;
import com.example.orderservice.integration.ProductNotResolvedException;
import com.example.orderservice.integration.RemoteServiceException;
import com.example.orderservice.integration.StockConflictException;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 把 Controller 中未单独处理的异常统一转换成 JSON。
 *
 * <p>HTTP 状态码表达错误类别，{@code code} 表达稳定原因；
 * 404/405/415 等客户端错误必须保留原状态码，不能被兜底成 500。</p>
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException exception) {
        log.debug("Parameter type mismatch: {}", exception.getName());
        return ResponseEntity.badRequest()
                .body(ApiResponse.failure(ErrorCode.INVALID_PARAMETER,
                        "参数格式错误：" + exception.getName()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException exception) {
        String message = exception.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(error -> error.getField() + "：" + error.getDefaultMessage())
                .orElse("请求参数校验失败");
        log.debug("Request validation failed: {}", message);
        return ResponseEntity.badRequest()
                .body(ApiResponse.failure(ErrorCode.VALIDATION_FAILED, message));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraintViolation(ConstraintViolationException exception) {
        String message = exception.getConstraintViolations().stream()
                .findFirst()
                .map(violation -> violation.getPropertyPath() + "：" + violation.getMessage())
                .orElse("请求参数校验失败");
        log.debug("Constraint violation: {}", message);
        return ResponseEntity.badRequest()
                .body(ApiResponse.failure(ErrorCode.VALIDATION_FAILED, message));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleUnreadableBody(HttpMessageNotReadableException exception) {
        log.debug("Request body is not readable", exception);
        return ResponseEntity.badRequest()
                .body(ApiResponse.failure(ErrorCode.MALFORMED_REQUEST, "请求体格式错误"));
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingParameter(MissingServletRequestParameterException exception) {
        log.debug("Missing request parameter: {}", exception.getParameterName());
        return ResponseEntity.badRequest()
                .body(ApiResponse.failure(ErrorCode.MISSING_PARAMETER,
                        "缺少请求参数：" + exception.getParameterName()));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNoResource(NoResourceFoundException exception) {
        log.debug("Resource not found: {}", exception.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiResponse.failure(ErrorCode.NOT_FOUND, "资源不存在"));
    }

    @ExceptionHandler(NoHandlerFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNoHandler(NoHandlerFoundException exception) {
        log.debug("No handler found: {}", exception.getRequestURL());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiResponse.failure(ErrorCode.NOT_FOUND, "资源不存在"));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException exception) {
        log.debug("Method not supported: {}", exception.getMethod());
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(ApiResponse.failure(ErrorCode.METHOD_NOT_ALLOWED,
                        "请求方法不支持：" + exception.getMethod()));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException exception) {
        log.debug("Media type not supported: {}", exception.getContentType());
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                .body(ApiResponse.failure(ErrorCode.UNSUPPORTED_MEDIA_TYPE,
                        "不支持的媒体类型：" + exception.getContentType()));
    }

    @ExceptionHandler(InvalidIdempotencyKeyException.class)
    public ResponseEntity<ApiResponse<Void>> handleInvalidIdempotencyKey(InvalidIdempotencyKeyException exception) {
        log.debug("Invalid idempotency key: {}", exception.getMessage());
        return ResponseEntity.badRequest()
                .body(ApiResponse.failure(ErrorCode.INVALID_IDEMPOTENCY_KEY, exception.getMessage()));
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    public ResponseEntity<ApiResponse<Void>> handleIdempotencyConflict(IdempotencyConflictException exception) {
        log.debug("Idempotency conflict: {}", exception.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiResponse.failure(ErrorCode.IDEMPOTENCY_CONFLICT, exception.getMessage()));
    }

    @ExceptionHandler(OrderNotFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleOrderNotFound(OrderNotFoundException exception) {
        log.debug("Order not found: {}", exception.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiResponse.failure(ErrorCode.ORDER_NOT_FOUND, exception.getMessage()));
    }

    @ExceptionHandler(OrderStateException.class)
    public ResponseEntity<ApiResponse<Void>> handleOrderState(OrderStateException exception) {
        log.debug("Illegal order state transition: {}", exception.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiResponse.failure(ErrorCode.ORDER_STATE_CONFLICT, exception.getMessage()));
    }

    @ExceptionHandler(OrderVersionConflictException.class)
    public ResponseEntity<ApiResponse<Void>> handleVersionConflict(OrderVersionConflictException exception) {
        log.debug("Order version conflict: {}", exception.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiResponse.failure(ErrorCode.ORDER_VERSION_CONFLICT, exception.getMessage()));
    }

    @ExceptionHandler(ProductNotResolvedException.class)
    public ResponseEntity<ApiResponse<Void>> handleProductNotResolved(ProductNotResolvedException exception) {
        log.debug("Product not resolved: {}", exception.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiResponse.failure(ErrorCode.PRODUCT_NOT_FOUND, exception.getMessage()));
    }

    @ExceptionHandler(StockConflictException.class)
    public ResponseEntity<ApiResponse<Void>> handleStockConflict(StockConflictException exception) {
        log.debug("Stock conflict: {}", exception.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiResponse.failure(ErrorCode.INSUFFICIENT_STOCK, exception.getMessage()));
    }

    @ExceptionHandler(CircuitOpenException.class)
    public ResponseEntity<ApiResponse<Void>> handleCircuitOpen(CircuitOpenException exception) {
        log.warn("Circuit is open: service={}", exception.service());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ApiResponse.failure(ErrorCode.DEPENDENCY_UNAVAILABLE,
                        "下游服务已熔断：" + exception.service()));
    }

    @ExceptionHandler(RemoteServiceException.class)
    public ResponseEntity<ApiResponse<Void>> handleRemoteService(RemoteServiceException exception) {
        log.warn("Downstream service failed: service={}, upstreamStatus={}",
                exception.service(), exception.upstreamStatus());
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(ApiResponse.failure(ErrorCode.DEPENDENCY_UNAVAILABLE,
                        "下游服务不可用：" + exception.service()));
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiResponse<Void>> handleAuthentication(AuthenticationException exception) {
        log.debug("Authentication failed: {}", exception.getMessage());
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiResponse.failure(ErrorCode.UNAUTHORIZED, "用户名或密码错误"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception exception) {
        log.error("Unhandled exception", exception);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.failure(ErrorCode.INTERNAL_ERROR, "服务器内部错误"));
    }
}
