package com.example.orderservice.client;

import com.example.orderservice.dto.PaymentRequest;
import com.example.orderservice.dto.PaymentResponse;
import org.slf4j.MDC;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class PaymentClient {
    private final RestClient restClient;

    public PaymentClient(RestClient.Builder builder) {
        ClientHttpRequestInterceptor correlationInterceptor = (request, body, execution) -> {
            String correlationId = MDC.get("correlationId");
            if (correlationId != null) request.getHeaders().set("X-Correlation-ID", correlationId);
            return execution.execute(request, body);
        };
        this.restClient = builder
                .baseUrl(System.getenv().getOrDefault("PAYMENT_SERVICE_URL", "http://localhost:8083"))
                .requestInterceptor(correlationInterceptor)
                .build();
    }

    public PaymentResponse processPayment(PaymentRequest request) {
        return restClient.post().uri("/payments").body(request).retrieve().body(PaymentResponse.class);
    }
}
