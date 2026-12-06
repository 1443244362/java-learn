package com.example.inventoryservice.inventory;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InventoryServiceTest {

    private final InventoryService inventoryService = new InventoryService();

    @Test
    void reserveDeductsAvailableAndAddsReserved() {
        Inventory result = inventoryService.reserve(1L, 2);

        assertThat(result.available()).isEqualTo(8);
        assertThat(result.reserved()).isEqualTo(2);
    }

    @Test
    void reserveFailsWhenNotEnoughStock() {
        assertThatThrownBy(() -> inventoryService.reserve(1L, 99))
                .isInstanceOf(InsufficientStockException.class)
                .hasMessageContaining("available=10");
    }

    @Test
    void reserveFailsWhenInventoryMissing() {
        assertThatThrownBy(() -> inventoryService.reserve(999L, 1))
                .isInstanceOf(InventoryNotFoundException.class);
    }
}
