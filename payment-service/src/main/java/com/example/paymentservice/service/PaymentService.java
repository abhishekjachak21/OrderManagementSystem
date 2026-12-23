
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

import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository paymentRepository;

    public PaymentResponse processPayment(PaymentRequest request) {
        log.info(
                "Payment processing started orderId={} paymentMethod={}",
                request.orderId(),
                request.paymentMethod()
        );

        Payment payment = new Payment();
        payment.setOrderId(request.orderId());
        payment.setAmount(request.amount());
        payment.setPaymentMethod(request.paymentMethod());
        payment.setCreatedAt(LocalDateTime.now());

        if (request.paymentMethod() == PaymentMethod.FAIL) {
            payment.setStatus(PaymentStatus.FAILED);
            payment.setTransactionId(null);
        } else {
            payment.setStatus(PaymentStatus.SUCCESS);
            payment.setTransactionId("TXN-" + UUID.randomUUID());
        }

        Payment saved = paymentRepository.save(payment);

        log.info(
                "Payment processing completed orderId={} paymentId={} status={}",
                saved.getOrderId(),
                saved.getId(),
                saved.getStatus()
        );

        return new PaymentResponse(
                saved.getId(),
                saved.getOrderId(),
                saved.getAmount(),
                saved.getStatus(),
                saved.getTransactionId()
        );
    }

    public PaymentResponse getPaymentByOrderId(Long orderId) {
        log.debug("Fetching payment by orderId={}", orderId);

        Payment payment = paymentRepository.findByOrderId(orderId).orElseThrow(() -> {
            log.warn("Payment not found orderId={}", orderId);
            return new RuntimeException("Payment not found");
        });

        return new PaymentResponse(
                payment.getId(),
                payment.getOrderId(),
                payment.getAmount(),
                payment.getStatus(),
                payment.getTransactionId()
        );
    }
}
