package com.example.orderservice.dto;

/** Request sent by the Saga orchestrator to Product Service. */
public record ReserveInventoryRequest(
        Long orderId,
        Long productId,
        Integer quantity
) {
}
