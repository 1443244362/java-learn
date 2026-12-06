package com.example.orderservice.integration;

/** 库存服务返回 409：可售库存不足。 */
public class StockConflictException extends RuntimeException {

    public StockConflictException(Long productId, int quantity) {
        super("库存不足：productId=" + productId + ", quantity=" + quantity);
    }
}
