package com.example.gatewayservice.web;

import com.example.gatewayservice.gateway.NoRouteException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.RestClientException;

@RestControllerAdvice
public class GatewayExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GatewayExceptionHandler.class);

    @ExceptionHandler(NoRouteException.class)
    public ResponseEntity<GatewayError> noRoute(NoRouteException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(GatewayError.of("NO_ROUTE", ex.getMessage()));
    }

    @ExceptionHandler(RestClientException.class)
    public ResponseEntity<GatewayError> downstreamUnavailable(RestClientException ex) {
        log.warn("gateway downstream error: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(GatewayError.of("DEPENDENCY_UNAVAILABLE", "下游服务不可用"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<GatewayError> unexpected(Exception ex) {
        log.error("gateway unexpected error", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(GatewayError.of("INTERNAL_ERROR", "网关内部错误"));
    }
}
