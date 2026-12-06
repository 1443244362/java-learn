package com.example.gatewayservice.gateway;

public class NoRouteException extends RuntimeException {

    public NoRouteException(String message) {
        super(message);
    }
}
