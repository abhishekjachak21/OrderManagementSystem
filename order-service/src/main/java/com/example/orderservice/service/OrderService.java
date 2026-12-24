package com.example.orderservice.service;

import com.example.orderservice.client.PaymentClient;
import com.example.orderservice.client.ProductClient;
import com.example.orderservice.dto.*;
import com.example.orderservice.entity.Order;
import com.example.orderservice.entity.OrderStatus;
import com.example.orderservice.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orderRepository;
    private final ProductClient productClient;
    private final PaymentClient paymentClient;

    /**
     * Persists an order before starting remote work. An Idempotency-Key lets
     * clients safely retry POST /orders after a timeout without creating
     * another order.
     */
    public OrderResponse createOrder(CreateOrderRequest request, String idempotencyKey) {
        validateCreateRequest(request);
        String key = normalizeKey(idempotencyKey);

        if (key != null) {
            Order existing = orderRepository.findByIdempotencyKey(key).orElse(null);
            if (existing != null) {
                verifySameRequest(existing, request);
                log.info("Resuming idempotent order request orderId={}", existing.getId());
                return advanceSaga(existing);
            }
        }

        // Fetch price once and persist the calculated amount with the order.
        ProductResponse product = productClient.getProduct(request.productId());
        BigDecimal amount = product.price().multiply(BigDecimal.valueOf(request.quantity()));

        Order order = new Order();
        order.setProductId(request.productId());
        order.setQuantity(request.quantity());
        order.setAmount(amount);
        order.setPaymentMethod(request.paymentMethod());
        order.setIdempotencyKey(key);
        order.setStatus(OrderStatus.CREATED);
        order.setCreatedAt(LocalDateTime.now());

        Order saved;
        try {
            saved = orderRepository.save(order);
        } catch (org.springframework.dao.DataIntegrityViolationException exception) {
            /*
             * Two requests can both pass the initial lookup. The unique
             * database constraint decides the winner; the losing request
             * reloads that committed order instead of returning HTTP 500.
             */
            if (key == null) {
                throw exception;
            }

            Order concurrentOrder = orderRepository.findByIdempotencyKey(key).orElse(null);
            if (concurrentOrder == null) {
                // The violation was caused by a different constraint.
                throw exception;
            }

            verifySameRequest(concurrentOrder, request);
            log.info("Concurrent idempotent request detected; reusing orderId={}",
                    concurrentOrder.getId());
            return advanceSaga(concurrentOrder);
        }

        log.info("Order persisted orderId={} status={}", saved.getId(), saved.getStatus());
        return advanceSaga(saved);
    }

    /**
     * Resume a non-terminal Saga from its persisted progress after a service
     * outage, timeout, or ambiguous HTTP response.
     */
    public OrderResponse resumeOrder(Long orderId) {
        Order order = orderRepository.findById(orderId).orElseThrow(() -> {
            log.warn("Order not found orderId={}", orderId);
            return new RuntimeException("Order not found");
        });
        return advanceSaga(order);
    }

    public OrderResponse getOrder(Long id) {
        Order order = orderRepository.findById(id).orElseThrow(() -> {
            log.warn("Order not found orderId={}", id);
            return new RuntimeException("Order not found");
        });
        return toResponse(order);
    }

    /**
     * Orchestration: reserve inventory -> process payment -> confirm inventory.
     * Each completed step is persisted. Remote operations are designed to be
     * idempotent so this method can safely repeat the current incomplete step.
     */
    private OrderResponse advanceSaga(Order order) {
        if (isTerminal(order.getStatus())) {
            return toResponse(order);
        }

        // Step 1: reserve stock before charging the customer.
        if (order.getStatus() == OrderStatus.CREATED) {
            productClient.reserveInventory(new ReserveInventoryRequest(
                    order.getId(), order.getProductId(), order.getQuantity()));
            order.setStatus(OrderStatus.INVENTORY_RESERVED);
            orderRepository.save(order);
            log.info("Saga inventory reserved orderId={}", order.getId());
        }

        // Step 2: process payment. If the response is lost, keep PAYMENT_PENDING.
        // A resume retries with the same orderId, which Payment Service deduplicates.
        if (order.getStatus() == OrderStatus.INVENTORY_RESERVED
                || order.getStatus() == OrderStatus.PAYMENT_PENDING) {
            order.setStatus(OrderStatus.PAYMENT_PENDING);
            orderRepository.save(order);

            PaymentResponse payment;
            try {
                payment = paymentClient.processPayment(new PaymentRequest(
                        order.getId(), order.getAmount(), order.getPaymentMethod()));
            } catch (RestClientException exception) {
                // Do not release stock: payment may have completed remotely.
                log.error("Payment outcome unknown; order remains PAYMENT_PENDING orderId={}",
                        order.getId(), exception);
                return toResponse(order);
            }

            order.setPaymentId(payment.paymentId());
            if (payment.status() == PaymentStatus.FAILED) {
                order.setStatus(OrderStatus.COMPENSATING);
                orderRepository.save(order);
                log.warn("Payment declined; starting inventory compensation orderId={}",
                        order.getId());
            } else {
                order.setStatus(OrderStatus.PAYMENT_COMPLETED);
                orderRepository.save(order);
                log.info("Payment completed orderId={} paymentId={}",
                        order.getId(), payment.paymentId());
            }
        }

        // Step 3A: compensation for a declined payment (release reserved stock).
        if (order.getStatus() == OrderStatus.COMPENSATING
                || order.getStatus() == OrderStatus.COMPENSATION_FAILED) {
            try {
                productClient.releaseReservation(order.getId());
                order.setStatus(OrderStatus.PAYMENT_FAILED);
                orderRepository.save(order);
                log.info("Inventory compensation completed orderId={}", order.getId());
            } catch (RestClientException | IllegalStateException exception) {
                order.setStatus(OrderStatus.COMPENSATION_FAILED);
                orderRepository.save(order);
                log.error("Inventory compensation failed orderId={}", order.getId(), exception);
            }
            return toResponse(order);
        }

        // Step 3B: successful payment; finalize the reservation. If this call
        // times out after committing, retrying confirm is safe and returns CONFIRMED.
        if (order.getStatus() == OrderStatus.PAYMENT_COMPLETED) {
            try {
                productClient.confirmReservation(order.getId());
                order.setStatus(OrderStatus.CONFIRMED);
                orderRepository.save(order);
                log.info("Saga completed successfully orderId={}", order.getId());
            } catch (RestClientException exception) {
                log.error("Inventory confirmation pending; resume orderId={}",
                        order.getId(), exception);
            }
        }

        return toResponse(order);
    }

    private boolean isTerminal(OrderStatus status) {
        return status == OrderStatus.CONFIRMED
                || status == OrderStatus.PAYMENT_FAILED
                || status == OrderStatus.CANCELLED;
    }

    private void validateCreateRequest(CreateOrderRequest request) {
        if (request == null || request.productId() == null || request.productId() <= 0
                || request.quantity() == null || request.quantity() <= 0
                || request.paymentMethod() == null) {
            throw new IllegalArgumentException("Invalid order request");
        }
    }

    private String normalizeKey(String key) {
        if (key == null || key.isBlank()) {
            return null; // optional for backward compatibility; clients should send it
        }
        String normalized = key.trim();
        if (normalized.length() > 100) {
            throw new IllegalArgumentException("Idempotency-Key must be at most 100 characters");
        }
        return normalized;
    }

    private void verifySameRequest(Order existing, CreateOrderRequest request) {
        if (!existing.getProductId().equals(request.productId())
                || !existing.getQuantity().equals(request.quantity())
                || existing.getPaymentMethod() != request.paymentMethod()) {
            throw new IllegalStateException(
                    "Idempotency-Key was already used with different order details");
        }
    }

    private OrderResponse toResponse(Order order) {
        return new OrderResponse(order.getId(), order.getProductId(), order.getQuantity(),
                order.getAmount(), order.getStatus(), order.getPaymentId());
    }
}
