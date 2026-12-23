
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

@Service
@RequiredArgsConstructor
public class ProductService {

    private static final Logger log = LoggerFactory.getLogger(ProductService.class);

    private final ProductRepository productRepository;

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
