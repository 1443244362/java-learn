package com.example.inventoryservice.inventory;

import com.example.inventoryservice.common.ApiResponse;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/inventory")
@Validated
public class InventoryController {

    private final InventoryService inventoryService;

    public InventoryController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @GetMapping("/{productId}")
    public ResponseEntity<ApiResponse<Inventory>> findById(@PathVariable Long productId) {
        return inventoryService.findById(productId)
                .map(inventory -> ResponseEntity.ok(ApiResponse.success(inventory)))
                .orElseGet(() -> ResponseEntity.status(404)
                        .body(ApiResponse.failure("INVENTORY_NOT_FOUND", "库存记录不存在：" + productId)));
    }

    @PostMapping("/{productId}/reserve")
    public ApiResponse<Inventory> reserve(@PathVariable Long productId,
                                          @RequestParam @Min(1) int quantity) {
        return ApiResponse.success(inventoryService.reserve(productId, quantity));
    }
}
