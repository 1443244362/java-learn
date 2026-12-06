package com.example.productservice.common;

/**
 * 学习项目里每个服务都保持同样的响应外壳。
 * 真实项目通常抽成共享 contract 模块，或直接由 OpenAPI 生成客户端。
 */
public record ApiResponse<T>(boolean success, String code, T data, String message) {

    public static <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>(true, "OK", data, "success");
    }

    public static <T> ApiResponse<T> failure(String code, String message) {
        return new ApiResponse<>(false, code, null, message);
    }
}
