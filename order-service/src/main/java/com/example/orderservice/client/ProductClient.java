
package com.example.orderservice.client;

import com.example.orderservice.dto.ProductResponse;
import com.example.orderservice.dto.StockUpdateRequest;
import com.example.orderservice.exception.ProductServiceUnavailableException;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import io.github.resilience4j.retry.annotation.Retry;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;

@Component
public class ProductClient {

    private final RestClient restClient;
    private static final Logger log = LoggerFactory.getLogger(ProductClient.class);


    public ProductClient(
            RestClient.Builder builder,
            @Qualifier("productServiceRequestFactory")
            ClientHttpRequestFactory productRequestFactory) {

        ClientHttpRequestInterceptor correlationInterceptor =
                (request, body, execution) -> {

                    String correlationId = MDC.get("correlationId");

                    if (correlationId != null) {
                        request.getHeaders()
                                .set("X-Correlation-ID", correlationId);
                    }

                    return execution.execute(request, body);
                };

        log.info("Product HTTP Request Factory: {}",
                productRequestFactory.getClass().getName());

        this.restClient = builder
                .baseUrl(System.getenv().getOrDefault(
                        "PRODUCT_SERVICE_URL",
                        "http://localhost:8082"))
                .requestFactory(productRequestFactory)
                .requestInterceptor(correlationInterceptor)
                .build();
    }

//    public ProductResponse getProduct(Long productId) {
//        return restClient.get()
//                .uri("/products/{id}", productId)
//                .retrieve()
//                .body(ProductResponse.class);
//    }

    @Retry(name = "productService", fallbackMethod = "getProductFallback")
    @CircuitBreaker(name = "productServiceCircuitBreaker")
    public ProductResponse getProduct(Long productId) {

        long startTime = System.nanoTime();

        try {
            return restClient.get()
                    .uri("/products/{id}", productId)
                    .retrieve()
                    .body(ProductResponse.class);

        } finally {
            long durationMs =
                    (System.nanoTime() - startTime) / 1_000_000;

            log.info("Product getProduct call completed in {} ms",
                    durationMs);
        }
    }

    private ProductResponse getProductFallback(Long productId, Throwable exception) {

        log.error(
                "Product Service unavailable for productId: {}. Reason: {}",
                productId,
                exception.getMessage()
        );

        throw new ProductServiceUnavailableException(
                "Product Service is currently unavailable. Please try again later.",
                exception
        );
    }

    public boolean checkAvailability(Long productId, Integer quantity) {
        return Boolean.TRUE.equals(
                restClient.get()
                        .uri(uriBuilder -> uriBuilder
                                .path("/products/{id}/availability")
                                .queryParam("quantity", quantity)
                                .build(productId))
                        .retrieve()
                        .body(Boolean.class));
    }

    public void reduceStock(Long productId, Integer quantity) {
        restClient.put()
                .uri("/products/{id}/stock", productId)
                .body(new StockUpdateRequest(quantity))
                .retrieve()
                .toBodilessEntity();
    }
}
