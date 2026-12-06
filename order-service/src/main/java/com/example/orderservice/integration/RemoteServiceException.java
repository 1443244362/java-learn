package com.example.orderservice.integration;

/**
 * 下游服务不可用/返回非预期状态。
 * 对调用方暴露 502，而不是把下游的 500 原样透传。
 */
public class RemoteServiceException extends RuntimeException {

    private final String service;
    private final int upstreamStatus;

    public RemoteServiceException(String service, int upstreamStatus, Throwable cause) {
        super("下游服务不可用：" + service + "（upstreamStatus=" + upstreamStatus + "）", cause);
        this.service = service;
        this.upstreamStatus = upstreamStatus;
    }

    public String service() {
        return service;
    }

    public int upstreamStatus() {
        return upstreamStatus;
    }
}
