package com.multivendor.marketplace.catalog.product;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ProductRepository extends JpaRepository<Product, UUID> {

    Optional<Product> findByIdAndVendorId(UUID id, UUID vendorId);

    Optional<Product> findBySlug(String slug);

    boolean existsBySlug(String slug);

    boolean existsByVendorIdAndSkuIn(UUID vendorId, java.util.Collection<String> skus);

    /** Marks a product and its variants deleted, together. */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true, clearAutomatically = true)
    @org.springframework.data.jpa.repository.Query(value = """
            with v as (update product_variants set deleted_at = :at where product_id = :id and deleted_at is null)
            update products set deleted_at = :at where id = :id and deleted_at is null""", nativeQuery = true)
    int softDelete(@org.springframework.data.repository.query.Param("id") UUID id,
                   @org.springframework.data.repository.query.Param("at") java.time.Instant at);
}
