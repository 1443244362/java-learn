package com.example.inventoryservice.inventory;

/**
 * 单个商品的库存快照。
 * available 是可售数量，reserved 是已预占但未扣减的数量。
 */
public record Inventory(Long productId, int available, int reserved) {
}
