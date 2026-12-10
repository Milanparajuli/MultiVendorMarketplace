package com.multivendor.marketplace.catalog.product;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ProductStatusChangeRepository extends JpaRepository<ProductStatusChange, UUID> {

    List<ProductStatusChange> findByProductIdOrderByCreatedAtAsc(UUID productId);
}
