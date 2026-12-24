package com.example.orderservice.entity;

/**
 * Persisted Saga progress. Intermediate states let the orchestrator resume
 * the next incomplete step after a timeout or temporary service outage.
 */
public enum OrderStatus {
    CREATED,
    INVENTORY_RESERVED,
    PAYMENT_PENDING,
    PAYMENT_COMPLETED,
    COMPENSATING,
    COMPENSATION_FAILED,
    PAYMENT_FAILED,
    CONFIRMED,
    CANCELLED
}
