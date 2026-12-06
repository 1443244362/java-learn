package com.example.orderservice.integration;

import com.example.orderservice.discovery.ServiceNames;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Component
public class InventoryClient {

    private final ServiceRestClientFactory clients;

    public InventoryClient(ServiceRestClientFactory clients) {
        this.clients = clients;
    }

    public InventoryView reserve(Long productId, int quantity) {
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
