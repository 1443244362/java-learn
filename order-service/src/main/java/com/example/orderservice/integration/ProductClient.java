package com.example.orderservice.integration;

import com.example.orderservice.discovery.ServiceNames;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.util.Optional;

@Component
public class ProductClient {

    private final ServiceRestClientFactory clients;

    public ProductClient(ServiceRestClientFactory clients) {
        this.clients = clients;
    }

    public Optional<ProductView> findByName(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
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
