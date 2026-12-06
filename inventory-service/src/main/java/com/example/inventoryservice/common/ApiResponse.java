package com.example.inventoryservice.common;

public record ApiResponse<T>(boolean success, String code, T data, String message) {

    public static <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>(true, "OK", data, "success");
    }

    public static <T> ApiResponse<T> failure(String code, String message) {
        return new ApiResponse<>(false, code, null, message);
    }
}
