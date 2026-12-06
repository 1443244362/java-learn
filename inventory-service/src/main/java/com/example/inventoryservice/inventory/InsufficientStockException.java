package com.example.inventoryservice.inventory;

public class InsufficientStockException extends RuntimeException {

    public InsufficientStockException(Long productId, int available, int requested) {
        super("库存不足：productId=" + productId + ", available=" + available + ", requested=" + requested);
    }
}
