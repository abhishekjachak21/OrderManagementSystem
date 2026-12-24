package com.example.paymentservice.dto;

/** Payment lifecycle, including the compensating refund state. */
public enum PaymentStatus {
    SUCCESS,
    FAILED,
    REFUNDED
}
