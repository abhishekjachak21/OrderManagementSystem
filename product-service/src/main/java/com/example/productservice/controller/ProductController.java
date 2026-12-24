package com.example.productservice.controller;

import com.example.productservice.dto.CreateProductRequest;
import com.example.productservice.dto.ProductResponse;
import com.example.productservice.dto.StockUpdateRequest;
import com.example.productservice.service.ProductService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import com.example.productservice.dto.ReserveInventoryRequest;
import com.example.productservice.dto.InventoryReservationResponse;
import com.example.productservice.entity.InventoryReservation;

@RequiredArgsConstructor
@RestController
@RequestMapping("/products")
public class ProductController {

    private final ProductService productService;


    @GetMapping("/{id}")
    public ProductResponse getProduct(@PathVariable Long id){

        return productService.getProduct(id);

    }

    @PostMapping("/reservations")
    public InventoryReservationResponse reserveInventory(
            @RequestBody ReserveInventoryRequest request) {

        InventoryReservation reservation = productService.reserveInventory(
                request.orderId(),
                request.productId(),
                request.quantity()
        );

        return new InventoryReservationResponse(
                reservation.getId(),
                reservation.getOrderId(),
                reservation.getProductId(),
                reservation.getQuantity(),
                reservation.getStatus(),
                reservation.getCreatedAt()
        );
    }

    @PutMapping("/reservations/{orderId}/confirm")
    public InventoryReservationResponse confirmReservation(
            @PathVariable Long orderId) {

        InventoryReservation reservation =
                productService.confirmReservation(orderId);

        return new InventoryReservationResponse(
                reservation.getId(),
                reservation.getOrderId(),
                reservation.getProductId(),
                reservation.getQuantity(),
                reservation.getStatus(),
                reservation.getCreatedAt()
        );
    }

    @PutMapping("/reservations/{orderId}/release")
    public InventoryReservationResponse releaseReservation(
            @PathVariable Long orderId) {

        InventoryReservation reservation =
                productService.releaseReservation(orderId);

        return new InventoryReservationResponse(
                reservation.getId(),
                reservation.getOrderId(),
                reservation.getProductId(),
                reservation.getQuantity(),
                reservation.getStatus(),
                reservation.getCreatedAt()
        );
    }

    @PutMapping("/{id}/stock")
    public ProductResponse reduceStock(
            @PathVariable Long id, @RequestBody StockUpdateRequest request) {

        return productService.reduceStock(id, request.quantity());
    }


    @GetMapping("/{id}/availability")
    public boolean checkAvailability(
            @PathVariable Long id,
            @RequestParam Integer quantity) {

        return productService.isAvailable(id, quantity);
    }

    @PostMapping
    public ProductResponse createProduct(@RequestBody CreateProductRequest request){

        return productService.createProduct(request);

    }


}