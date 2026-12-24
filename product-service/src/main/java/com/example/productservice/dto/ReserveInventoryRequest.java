package com.example.productservice.dto;

public record ReserveInventoryRequest(
        Long orderId,
        Long productId,
        Integer quantity
) {
}