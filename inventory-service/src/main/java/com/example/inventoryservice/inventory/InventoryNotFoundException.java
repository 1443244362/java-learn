package com.example.inventoryservice.inventory;

public class InventoryNotFoundException extends RuntimeException {

    public InventoryNotFoundException(Long productId) {
        super("库存记录不存在：" + productId);
    }
}
