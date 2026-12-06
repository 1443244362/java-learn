package com.example.orderservice.integration;

/**
 * 熔断器已打开，当前调用被直接拒绝，没有真正发到下游。
 */
public class CircuitOpenException extends RuntimeException {

    private final String service;

    public CircuitOpenException(String service) {
        super("下游服务熔断：" + service);
        this.service = service;
    }

    public String service() {
        return service;
    }
}
