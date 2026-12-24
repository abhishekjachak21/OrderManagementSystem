package com.example.orderservice.dto;

import java.time.LocalDateTime;

/** Product Service reservation response consumed by the Order Saga. */
public record InventoryReservationResponse(
        Long id,
        Long orderId,
        Long productId,
        Integer quantity,
        String status,
        LocalDateTime createdAt
) {
}
