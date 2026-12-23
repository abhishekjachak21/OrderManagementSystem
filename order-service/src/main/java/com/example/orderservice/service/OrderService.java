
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

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orderRepository;
    private final ProductClient productClient;
    private final PaymentClient paymentClient;

    public OrderResponse createOrder(CreateOrderRequest request) {
        log.info(
                "Order creation started productId={} quantity={}",
                request.productId(),
                request.quantity()
        );

        ProductResponse product = productClient.getProduct(request.productId());

        log.debug("Product details retrieved productId={}", request.productId());

        boolean available = productClient.checkAvailability(
                request.productId(),
                request.quantity()
        );

        if (!available) {
            log.warn(
                    "Order rejected due to insufficient stock productId={} quantity={}",
                    request.productId(),
                    request.quantity()
            );

            throw new RuntimeException("Insufficient stock");
        }

        BigDecimal amount = product.price().multiply(
                BigDecimal.valueOf(request.quantity())
        );

        Order order = new Order();
        order.setProductId(request.productId());
        order.setQuantity(request.quantity());
        order.setAmount(amount);
        order.setStatus(OrderStatus.CREATED);
        order.setCreatedAt(LocalDateTime.now());

        Order savedOrder = orderRepository.save(order);

        log.info(
                "Order persisted orderId={} status={}",
                savedOrder.getId(),
                savedOrder.getStatus()
        );

        log.info("Payment processing started orderId={}", savedOrder.getId());

        PaymentResponse payment = paymentClient.processPayment(
                new PaymentRequest(
                        savedOrder.getId(),
                        amount,
                        request.paymentMethod()
                )
        );

        if (payment.status() == PaymentStatus.FAILED) {
            savedOrder.setStatus(OrderStatus.PAYMENT_FAILED);
            savedOrder.setPaymentId(payment.paymentId());

            orderRepository.save(savedOrder);

            log.warn(
                    "Payment failed orderId={} paymentId={}",
                    savedOrder.getId(),
                    payment.paymentId()
            );

            return toResponse(savedOrder);
        }

        log.info(
                "Payment succeeded orderId={} paymentId={}",
                savedOrder.getId(),
                payment.paymentId()
        );

        productClient.reduceStock(
                request.productId(),
                request.quantity()
        );

        log.info(
                "Product stock reduced orderId={} productId={} quantity={}",
                savedOrder.getId(),
                request.productId(),
                request.quantity()
        );

        savedOrder.setStatus(OrderStatus.CONFIRMED);
        savedOrder.setPaymentId(payment.paymentId());

        Order finalOrder = orderRepository.save(savedOrder);

        log.info(
                "Order confirmed orderId={} paymentId={}",
                finalOrder.getId(),
                payment.paymentId()
        );

        return toResponse(finalOrder);
    }

    public OrderResponse getOrder(Long id) {
        log.debug("Fetching order orderId={}", id);

        Order order = orderRepository.findById(id).orElseThrow(() -> {
            log.warn("Order not found orderId={}", id);
            return new RuntimeException("Order not found");
        });

        return toResponse(order);
    }

    private OrderResponse toResponse(Order order) {
        return new OrderResponse(
                order.getId(),
                order.getProductId(),
                order.getQuantity(),
                order.getAmount(),
                order.getStatus(),
                order.getPaymentId()
        );
    }
}
