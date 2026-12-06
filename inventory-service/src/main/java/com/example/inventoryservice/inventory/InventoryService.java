package com.example.inventoryservice.inventory;

import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class InventoryService {

    private final ConcurrentHashMap<Long, Inventory> inventories = new ConcurrentHashMap<>(Map.of(
            1L, new Inventory(1L, 10, 0),
            2L, new Inventory(2L, 3, 0),
            3L, new Inventory(3L, 0, 0)
    ));

    public Optional<Inventory> findById(Long productId) {
        return Optional.ofNullable(inventories.get(productId));
    }

    /**
     * 预占库存。compute 对同一个 key 是原子的，教学阶段用它替代数据库行锁。
     * 真实项目应落库：UPDATE inventory SET available = available - ? WHERE ... AND available >= ?。
     */
    public Inventory reserve(Long productId, int quantity) {
        return inventories.compute(productId, (id, current) -> {
            if (current == null) {
                throw new InventoryNotFoundException(id);
            }
            if (current.available() < quantity) {
                throw new InsufficientStockException(id, current.available(), quantity);
            }
            return new Inventory(id, current.available() - quantity, current.reserved() + quantity);
        });
    }
}
