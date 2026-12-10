package com.multivendor.marketplace.catalog.product;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ProductRepository extends JpaRepository<Product, UUID> {

    Optional<Product> findByIdAndVendorId(UUID id, UUID vendorId);

    Optional<Product> findBySlug(String slug);

    boolean existsBySlug(String slug);

    boolean existsByVendorIdAndSkuIn(UUID vendorId, java.util.Collection<String> skus);
}
