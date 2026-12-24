package com.example.productservice.service;

import com.example.productservice.dto.CreateProductRequest;
import com.example.productservice.dto.ProductResponse;
import com.example.productservice.entity.InventoryReservation;
import com.example.productservice.entity.Product;
import com.example.productservice.entity.ReservationStatus;
import com.example.productservice.repository.InventoryReservationRepository;
import com.example.productservice.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    /**
     * Legacy endpoint retained for compatibility. The Order Saga uses
     * reserveInventory/releaseReservation so the stock change is traceable.
     */
    @Transactional
    public ProductResponse reduceStock(Long id, Integer quantity) {
        validateQuantity(quantity);
        Product product = productRepository.findById(id).orElseThrow(() ->
                new RuntimeException("Product not found"));

        if (product.getStock() < quantity) {
            throw new RuntimeException("Insufficient stock");
        }

        product.setStock(product.getStock() - quantity);
        Product updated = productRepository.save(product);
        log.info("Stock reduced productId={} remainingStock={}", id, updated.getStock());
        return toResponse(updated);
    }

    /**
     * Saga forward operation. A unique orderId reservation is the durable
     * idempotency record. Stock decrement and reservation insert share one
     * local transaction, so either both commit or both roll back.
     */
    @Transactional
    public InventoryReservation reserveInventory(Long orderId, Long productId, Integer quantity) {
        validateReservationRequest(orderId, productId, quantity);

        InventoryReservation existing = reservationRepository.findByOrderId(orderId).orElse(null);
        if (existing != null) {
            verifySameReservation(existing, productId, quantity);
            return existing;
        }

        if (!productRepository.existsById(productId)) {
            throw new RuntimeException("Product not found");
        }

        // One conditional SQL update prevents two orders from overselling stock.
        int updatedRows = productRepository.reserveStock(productId, quantity);
        if (updatedRows == 0) {
            throw new RuntimeException("Insufficient stock");
        }

        InventoryReservation reservation = new InventoryReservation();
        reservation.setOrderId(orderId);
        reservation.setProductId(productId);
        reservation.setQuantity(quantity);
        reservation.setStatus(ReservationStatus.RESERVED);
        reservation.setCreatedAt(LocalDateTime.now());

        // A duplicate orderId insert failure also rolls back the stock update.
        return reservationRepository.save(reservation);
    }

    /**
     * Payment success: RESERVED -> CONFIRMED. No stock update is needed because
     * stock was deducted at reservation time.
     */
    @Transactional
    public InventoryReservation confirmReservation(Long orderId) {
        InventoryReservation reservation = getReservation(orderId);

        if (reservation.getStatus() == ReservationStatus.CONFIRMED) {
            return reservation;
        }
        if (reservation.getStatus() == ReservationStatus.RELEASED) {
            throw new IllegalStateException("Cannot confirm a released reservation");
        }

        int updatedRows = reservationRepository.updateReservationStatus(
                orderId, ReservationStatus.RESERVED, ReservationStatus.CONFIRMED);

        if (updatedRows == 0) {
            InventoryReservation current = getReservation(orderId);
            if (current.getStatus() == ReservationStatus.CONFIRMED) {
                return current; // Another retry completed the same transition.
            }
            throw new IllegalStateException("Reservation could not be confirmed");
        }

        reservation.setStatus(ReservationStatus.CONFIRMED);
        log.info("Inventory confirmed orderId={}", orderId);
        return reservation;
    }

    /**
     * Payment failure compensation: RESERVED -> RELEASED, then restore stock.
     * Only the caller that wins the conditional transition can add stock back.
     */
    @Transactional
    public InventoryReservation releaseReservation(Long orderId) {
        InventoryReservation reservation = getReservation(orderId);

        if (reservation.getStatus() == ReservationStatus.RELEASED) {
            return reservation; // Idempotent repeated compensation.
        }
        if (reservation.getStatus() == ReservationStatus.CONFIRMED) {
            throw new IllegalStateException("Cannot release a confirmed reservation");
        }

        int updatedRows = reservationRepository.updateReservationStatus(
                orderId, ReservationStatus.RESERVED, ReservationStatus.RELEASED);

        if (updatedRows == 0) {
            InventoryReservation current = getReservation(orderId);
            if (current.getStatus() == ReservationStatus.RELEASED) {
                return current;
            }
            throw new IllegalStateException("Reservation could not be released");
        }

        int restoredRows = productRepository.releaseStock(
                reservation.getProductId(), reservation.getQuantity());

        if (restoredRows != 1) {
            // The reservation status update is rolled back as well.
            throw new IllegalStateException("Failed to restore product stock");
        }

        reservation.setStatus(ReservationStatus.RELEASED);
        log.info("Inventory released orderId={} productId={} quantity={}",
                orderId, reservation.getProductId(), reservation.getQuantity());
        return reservation;
    }

    public boolean isAvailable(Long id, Integer quantity) {
        validateQuantity(quantity);
        Product product = productRepository.findById(id).orElseThrow(() ->
                new RuntimeException("Product not found"));
        return product.getStock() >= quantity;
    }

    private InventoryReservation getReservation(Long orderId) {
        if (orderId == null) {
            throw new IllegalArgumentException("orderId is required");
        }
        return reservationRepository.findByOrderId(orderId)
                .orElseThrow(() -> new RuntimeException("Reservation not found"));
    }

    private void validateReservationRequest(Long orderId, Long productId, Integer quantity) {
        if (orderId == null || productId == null || productId <= 0) {
            throw new IllegalArgumentException("orderId and a valid productId are required");
        }
        validateQuantity(quantity);
    }

    private void validateQuantity(Integer quantity) {
        if (quantity == null || quantity <= 0) {
            throw new IllegalArgumentException("quantity must be greater than zero");
        }
    }

    private void verifySameReservation(
            InventoryReservation reservation, Long productId, Integer quantity) {
        if (!reservation.getProductId().equals(productId)
                || !reservation.getQuantity().equals(quantity)) {
            throw new IllegalStateException(
                    "This orderId already has a reservation with different details");
        }
        if (reservation.getStatus() == ReservationStatus.RELEASED) {
            throw new IllegalStateException("This order's reservation has already been released");
        }
    }

    private ProductResponse toResponse(Product product) {
        return new ProductResponse(
                product.getId(), product.getName(), product.getPrice(), product.getStock());
    }
}
