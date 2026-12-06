package com.example.orderservice.integration;

import com.example.orderservice.discovery.ServiceNames;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;

@Component
public class InventoryClient {

    private final ServiceRestClientFactory clients;
    private final CircuitBreaker circuitBreaker;
    private final TimeLimiter timeLimiter;
    private final ExecutorService executor;

    public InventoryClient(ServiceRestClientFactory clients,
                           CircuitBreakerRegistry circuitBreakerRegistry,
                           TimeLimiterRegistry timeLimiterRegistry,
                           ExecutorService resilienceExecutor) {
        this.clients = clients;
        this.circuitBreaker = circuitBreakerRegistry.circuitBreaker("inventoryService");
        this.timeLimiter = timeLimiterRegistry.timeLimiter("inventoryService");
        this.executor = resilienceExecutor;
    }

    public InventoryView reserve(Long productId, int quantity) {
        Callable<InventoryView> callable = timeLimiter.decorateFutureSupplier(
                () -> executor.submit(() -> circuitBreaker.decorateSupplier(() -> doReserve(productId, quantity)).get()));
        try {
            return callable.call();
        } catch (Exception ex) {
            Throwable cause = ex instanceof ExecutionException && ex.getCause() != null ? ex.getCause() : ex;
            if (cause instanceof CallNotPermittedException) {
                throw new CircuitOpenException("inventory-service");
            }
            if (cause instanceof StockConflictException stockConflictException) {
                throw stockConflictException;
            }
            if (cause instanceof RemoteServiceException remoteServiceException) {
                throw remoteServiceException;
            }
            throw new RemoteServiceException("inventory-service", 0, cause);
        }
    }

    private InventoryView doReserve(Long productId, int quantity) {
        RestClient restClient = clients.create(ServiceNames.INVENTORY);
        try {
            Envelope response = restClient.post()
                    .uri(builder -> builder.path("/api/inventory/{productId}/reserve")
                            .queryParam("quantity", quantity)
                            .build(productId))
                    .retrieve()
                    .body(Envelope.class);
            if (response == null || !response.success()) {
                throw new RemoteServiceException("inventory-service", 200, null);
            }
            return response.data();
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 409) {
                throw new StockConflictException(productId, quantity);
            }
            throw new RemoteServiceException("inventory-service", ex.getStatusCode().value(), ex);
        } catch (RestClientException ex) {
            throw new RemoteServiceException("inventory-service", 0, ex);
        }
    }

    public record InventoryView(Long productId, int available, int reserved) {
    }

    public record Envelope(boolean success, String code, InventoryView data, String message) {
    }
}
