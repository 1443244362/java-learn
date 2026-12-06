package com.example.orderservice.order;

/** 幂等键格式非法，例如超过 64 个字符。由全局异常处理器转成 400。 */
public class InvalidIdempotencyKeyException extends RuntimeException {

    public InvalidIdempotencyKeyException(String message) {
        super(message);
    }
}
