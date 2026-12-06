package com.example.orderservice.order;

/** 同一个幂等键的并发请求冲突；客户端应重试并复用第一次的结果。 */
public class IdempotencyConflictException extends RuntimeException {

    public IdempotencyConflictException(String key) {
        super("相同幂等键的请求正在处理，请稍后重试：" + key);
    }
}
