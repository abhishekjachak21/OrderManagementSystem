
package com.example.productservice.service;

import com.example.productservice.dto.CreateProductRequest;
import com.example.productservice.dto.ProductResponse;
import com.example.productservice.entity.Product;
import com.example.productservice.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.example.productservice.entity.InventoryReservation;
import com.example.productservice.entity.ReservationStatus;
import com.example.productservice.repository.InventoryReservationRepository;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class ProductService {

    private static final Logger log = LoggerFactory.getLogger(ProductService.class);

    private final ProductRepository productRepository;
    private final InventoryReservationRepository reservationRepository;

    public ProductResponse createProduct(CreateProductRequest request) {
        log.info("Product creation started stock={}", request.stock());

        Product product = new Product();
        product.setName(request.name());
        product.setPrice(request.price());
        product.setStock(request.stock());

        Product saved = productRepository.save(product);

        log.info("Product created productId={} stock={}", saved.getId(), saved.getStock());

        return toResponse(saved);
    }

    public ProductResponse getProduct(Long id) {
        log.debug("Fetching product productId={}", id);

        Product product = productRepository.findById(id).orElseThrow(() -> {
            log.warn("Product not found productId={}", id);
            return new RuntimeException("Product not found");
        });

        return toResponse(product);
    }

    // TEMPORARY: Simulate slow Product Service response
//    public ProductResponse getProduct(Long id) {
//        log.info("Fetching product productId={}", id);
//
//        try {
//            log.info("Simulating 5-second delay...");
//            Thread.sleep(5000);
//        } catch (InterruptedException e) {
//            Thread.currentThread().interrupt();
//            throw new RuntimeException("Product request interrupted", e);
//        }
//
//        Product product = productRepository.findById(id).orElseThrow(() -> {
//            log.warn("Product not found productId={}", id);
//            return new RuntimeException("Product not found");
//        });
//
//        return toResponse(product);
//    }

    @Transactional
    public ProductResponse reduceStock(Long id, Integer quantity) {
        log.info("Stock reduction requested productId={} quantity={}", id, quantity);

        Product product = productRepository.findById(id).orElseThrow(() -> {
            log.warn("Product not found for stock reduction productId={}", id);
            return new RuntimeException("Product not found");
        });

        if (product.getStock() < quantity) {
            log.warn(
                    "Stock reduction rejected productId={} available={} requested={}",
                    id,
                    product.getStock(),
                    quantity
            );

            throw new RuntimeException("Insufficient stock");
        }

        product.setStock(product.getStock() - quantity);

        Product updated = productRepository.save(product);

        log.info("Stock reduced productId={} remainingStock={}", id, updated.getStock());

        return toResponse(updated);
    }


    @Transactional
    public InventoryReservation reserveInventory(
            Long orderId,
            Long productId,
            Integer quantity
    ) {

        log.info(
                "Inventory reservation requested orderId={} productId={} quantity={}",
                orderId, productId, quantity
        );

        // 1. Validate request
        if (orderId == null || productId == null ||
                quantity == null || quantity <= 0) {
            throw new IllegalArgumentException("Invalid reservation request");
        }

        // 2. Check whether this order already has a reservation
        var existingReservation = reservationRepository.findByOrderId(orderId);

        if (existingReservation.isPresent()) {

            InventoryReservation reservation = existingReservation.get();

            // Same orderId must not be reused with different details
            if (!reservation.getProductId().equals(productId) ||
                    !reservation.getQuantity().equals(quantity)) {
                throw new IllegalStateException(
                        "Reservation already exists with different details"
                );
            }

            log.info(
                    "Existing reservation found orderId={} status={}",
                    orderId, reservation.getStatus()
            );

            return reservation;
        }

        // 3. Check whether product exists
        if (!productRepository.existsById(productId)) {
            throw new RuntimeException("Product not found");
        }

        // 4. Atomically reserve stock
        int updatedRows = productRepository.reserveStock(productId, quantity);

        if (updatedRows == 0) {
            log.warn(
                    "Inventory reservation failed orderId={} productId={} quantity={}",
                    orderId, productId, quantity
            );

            throw new RuntimeException("Insufficient stock");
        }

        // 5. Create reservation record
        InventoryReservation reservation = new InventoryReservation();

        reservation.setOrderId(orderId);
        reservation.setProductId(productId);
        reservation.setQuantity(quantity);
        reservation.setStatus(ReservationStatus.RESERVED);
        reservation.setCreatedAt(LocalDateTime.now());

        InventoryReservation savedReservation =
                reservationRepository.save(reservation);

        log.info(
                "Inventory reserved successfully orderId={} productId={} quantity={}",
                orderId, productId, quantity
        );

        return savedReservation;
    }


    @Transactional
    public InventoryReservation confirmReservation(Long orderId) {

        log.info("Inventory confirmation requested orderId={}", orderId);

        InventoryReservation reservation = reservationRepository
                .findByOrderId(orderId)
                .orElseThrow(() -> new RuntimeException("Reservation not found"));

        // Idempotency: repeated confirmation should not cause problems
        if (reservation.getStatus() == ReservationStatus.CONFIRMED) {
            log.info("Reservation already confirmed orderId={}", orderId);
            return reservation;
        }

        // A released reservation cannot be confirmed
        if (reservation.getStatus() == ReservationStatus.RELEASED) {
            throw new IllegalStateException(
                    "Cannot confirm a released reservation"
            );
        }

        reservation.setStatus(ReservationStatus.CONFIRMED);

        InventoryReservation confirmedReservation =
                reservationRepository.save(reservation);

        log.info("Inventory confirmed successfully orderId={}", orderId);

        return confirmedReservation;
    }

    @Transactional
    public InventoryReservation releaseReservation(Long orderId) {

        log.info("Inventory release requested orderId={}", orderId);

        InventoryReservation reservation = reservationRepository
                .findByOrderId(orderId)
                .orElseThrow(() -> new RuntimeException("Reservation not found"));

        // Already released: idempotent response
        if (reservation.getStatus() == ReservationStatus.RELEASED) {
            log.info("Reservation already released orderId={}", orderId);
            return reservation;
        }

        // Confirmed inventory cannot be released
        if (reservation.getStatus() == ReservationStatus.CONFIRMED) {
            throw new IllegalStateException(
                    "Cannot release a confirmed reservation"
            );
        }

        // Atomically change RESERVED -> RELEASED
        int updatedRows = reservationRepository.updateReservationStatus(
                orderId,
                ReservationStatus.RESERVED,
                ReservationStatus.RELEASED
        );

        if (updatedRows == 0) {
            throw new IllegalStateException(
                    "Reservation could not be released"
            );
        }

        // Restore stock
        int restoredRows = productRepository.releaseStock(
                reservation.getProductId(),
                reservation.getQuantity()
        );

        if (restoredRows == 0) {
            throw new RuntimeException("Failed to restore product stock");
        }

        // Reflect updated status in returned entity
        reservation.setStatus(ReservationStatus.RELEASED);

        log.info(
                "Inventory released successfully orderId={} productId={} quantity={}",
                orderId,
                reservation.getProductId(),
                reservation.getQuantity()
        );

        return reservation;
    }

    public boolean isAvailable(Long id, Integer quantity) {
        Product product = productRepository.findById(id).orElseThrow(() -> {
            log.warn("Product not found during availability check productId={}", id);
            return new RuntimeException("Product not found");
        });

        boolean available = product.getStock() >= quantity;

        log.debug(
                "Stock availability checked productId={} requested={} available={}",
                id,
                quantity,
                available
        );

        return available;
    }

    private ProductResponse toResponse(Product product) {
        return new ProductResponse(
                product.getId(),
                product.getName(),
                product.getPrice(),
                product.getStock()
        );
    }
}
