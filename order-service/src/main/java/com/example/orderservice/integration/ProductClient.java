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

import java.math.BigDecimal;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;

@Component
public class ProductClient {

    private final ServiceRestClientFactory clients;
    private final CircuitBreaker circuitBreaker;
    private final TimeLimiter timeLimiter;
    private final ExecutorService executor;

    public ProductClient(ServiceRestClientFactory clients,
                         CircuitBreakerRegistry circuitBreakerRegistry,
                         TimeLimiterRegistry timeLimiterRegistry,
                         ExecutorService resilienceExecutor) {
        this.clients = clients;
        this.circuitBreaker = circuitBreakerRegistry.circuitBreaker("productService");
        this.timeLimiter = timeLimiterRegistry.timeLimiter("productService");
        this.executor = resilienceExecutor;
    }

    public Optional<ProductView> findByName(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        Callable<Optional<ProductView>> callable = timeLimiter.decorateFutureSupplier(
                () -> executor.submit(() -> circuitBreaker.decorateSupplier(() -> doFind(name)).get()));
        try {
            return callable.call();
        } catch (Exception ex) {
            Throwable cause = ex instanceof ExecutionException && ex.getCause() != null ? ex.getCause() : ex;
            if (cause instanceof CallNotPermittedException) {
                throw new CircuitOpenException("product-service");
            }
            if (cause instanceof RemoteServiceException remoteServiceException) {
                throw remoteServiceException;
            }
            // TimeLimiter 超时是 TimeoutException；网络/线程异常也统一按“下游不可达”处理。
            throw new RemoteServiceException("product-service", 0, cause);
        }
    }

    private Optional<ProductView> doFind(String name) {
        RestClient restClient = clients.create(ServiceNames.PRODUCT);
        try {
            Envelope response = restClient.get()
                    .uri(builder -> builder.path("/api/products").queryParam("name", name).build())
                    .retrieve()
                    .body(Envelope.class);
            if (response == null || !response.success()) {
                throw new RemoteServiceException("product-service", 200, null);
            }
            return Optional.ofNullable(response.data());
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 404) {
                return Optional.empty();
            }
            throw new RemoteServiceException("product-service", ex.getStatusCode().value(), ex);
        } catch (RestClientException ex) {
            throw new RemoteServiceException("product-service", 0, ex);
        }
    }

    public record ProductView(Long id, String name, BigDecimal price) {
    }

    public record Envelope(boolean success, String code, ProductView data, String message) {
    }
}
