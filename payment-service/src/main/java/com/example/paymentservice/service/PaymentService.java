package com.example.paymentservice.service;

import com.example.paymentservice.dto.PaymentMethod;
import com.example.paymentservice.dto.PaymentRequest;
import com.example.paymentservice.dto.PaymentResponse;
import com.example.paymentservice.dto.PaymentStatus;
import com.example.paymentservice.entity.Payment;
import com.example.paymentservice.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private final PaymentRepository paymentRepository;

    /**
     * orderId is the payment idempotency key inside this service.
     * A retry returns the original result rather than creating another payment.
     * A real gateway integration must also send this key to the provider;
     * a database constraint cannot prevent duplicate external charges.
     */
    @Transactional
    public PaymentResponse processPayment(PaymentRequest request) {
        validate(request);
        log.info("Payment requested orderId={} method={}", request.orderId(), request.paymentMethod());

        Payment existing = paymentRepository.findByOrderId(request.orderId()).orElse(null);
        if (existing != null) {
            verifySameRequest(existing, request);
            log.info("Idempotent payment retry; returning existing result orderId={} status={}",
                    existing.getOrderId(), existing.getStatus());
            return toResponse(existing);
        }

        Payment payment = new Payment();
        payment.setOrderId(request.orderId());
        payment.setAmount(request.amount());
        payment.setPaymentMethod(request.paymentMethod());
        payment.setCreatedAt(LocalDateTime.now());

        // This project simulates gateway outcomes; replace with provider API in production.
        if (request.paymentMethod() == PaymentMethod.FAIL) {
            payment.setStatus(PaymentStatus.FAILED);
        } else {
            payment.setStatus(PaymentStatus.SUCCESS);
            payment.setTransactionId("TXN-" + UUID.randomUUID());
        }

        Payment saved = paymentRepository.save(payment);
        log.info("Payment result persisted orderId={} paymentId={} status={}",
                saved.getOrderId(), saved.getId(), saved.getStatus());
        return toResponse(saved);
    }

    public PaymentResponse getPaymentByOrderId(Long orderId) {
        Payment payment = paymentRepository.findByOrderId(orderId)
                .orElseThrow(() -> new RuntimeException("Payment not found"));
        return toResponse(payment);
    }

    /**
     * Compensation endpoint for a successful payment. This sample changes the
     * simulated state; a real implementation must invoke the provider refund
     * API with its own idempotency key before marking the payment REFUNDED.
     */
    @Transactional
    public PaymentResponse refundPayment(Long orderId) {
        Payment payment = paymentRepository.findByOrderIdForUpdate(orderId)
                .orElseThrow(() -> new RuntimeException("Payment not found"));

        if (payment.getStatus() == PaymentStatus.REFUNDED) {
            log.info("Payment already refunded orderId={}", orderId);
            return toResponse(payment);
        }
        if (payment.getStatus() != PaymentStatus.SUCCESS) {
            throw new IllegalStateException("Only a successful payment can be refunded");
        }

        payment.setStatus(PaymentStatus.REFUNDED);
        Payment refunded = paymentRepository.save(payment);
        log.info("Payment refunded orderId={} paymentId={}", orderId, refunded.getId());
        return toResponse(refunded);
    }

    private void validate(PaymentRequest request) {
        if (request == null || request.orderId() == null || request.amount() == null
                || request.amount().compareTo(BigDecimal.ZERO) <= 0
                || request.paymentMethod() == null) {
            throw new IllegalArgumentException("Invalid payment request");
        }
    }

    private void verifySameRequest(Payment existing, PaymentRequest request) {
        boolean sameAmount = existing.getAmount().compareTo(request.amount()) == 0;
        boolean sameMethod = existing.getPaymentMethod() == request.paymentMethod();
        if (!sameAmount || !sameMethod) {
            throw new IllegalStateException(
                    "This orderId already has a payment with different request details");
        }
    }

    private PaymentResponse toResponse(Payment payment) {
        return new PaymentResponse(
                payment.getId(), payment.getOrderId(), payment.getAmount(),
                payment.getStatus(), payment.getTransactionId());
    }
}
