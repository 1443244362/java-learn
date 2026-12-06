package com.example.orderservice.common;

/** 所有 API 共用的 JSON 响应外壳。 */
public record ApiResponse<T>(boolean success, String code, T data, String message) {

    public static <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>(true, ErrorCode.OK, data, "success");
    }

    public static <T> ApiResponse<T> failure(String code, String message) {
        return new ApiResponse<>(false, code, null, message);
    }
}
