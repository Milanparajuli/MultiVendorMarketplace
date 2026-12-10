package com.multivendor.marketplace.catalog.product;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ProductVariantRepository extends JpaRepository<ProductVariant, UUID> {

    List<ProductVariant> findByProductIdOrderByCreatedAtAsc(UUID productId);

    boolean existsByVendorIdAndSkuIn(UUID vendorId, Collection<String> skus);

    long countByProductId(UUID productId);
}
