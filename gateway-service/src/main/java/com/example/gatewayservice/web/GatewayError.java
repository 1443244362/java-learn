package com.example.gatewayservice.web;

/**
 * 网关统一错误体，保持与业务服务相同的 {success, code, data, message} 形状。
 */
public record GatewayError(boolean success, String code, Object data, String message) {

    public static GatewayError of(String code, String message) {
        return new GatewayError(false, code, null, message);
    }
}
