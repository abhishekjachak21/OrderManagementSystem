package com.example.productservice.dto;

import com.example.productservice.entity.ReservationStatus;
import java.time.LocalDateTime;

public record InventoryReservationResponse(
        Long id,
        Long orderId,
        Long productId,
        Integer quantity,
        ReservationStatus status,
        LocalDateTime createdAt
) {
}