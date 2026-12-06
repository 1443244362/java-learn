package com.example.inventoryservice.common;

import com.example.inventoryservice.inventory.InsufficientStockException;
import com.example.inventoryservice.inventory.InventoryNotFoundException;
import jakarta.validation.ConstraintViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(InventoryNotFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotFound(InventoryNotFoundException ex) {
        return ResponseEntity.status(404)
                .body(ApiResponse.failure("INVENTORY_NOT_FOUND", ex.getMessage()));
    }

    @ExceptionHandler(InsufficientStockException.class)
    public ResponseEntity<ApiResponse<Void>> handleInsufficientStock(InsufficientStockException ex) {
        return ResponseEntity.status(409)
                .body(ApiResponse.failure("INSUFFICIENT_STOCK", ex.getMessage()));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraintViolation(ConstraintViolationException ex) {
        return ResponseEntity.badRequest()
                .body(ApiResponse.failure("VALIDATION_FAILED", ex.getMessage()));
    }
}
