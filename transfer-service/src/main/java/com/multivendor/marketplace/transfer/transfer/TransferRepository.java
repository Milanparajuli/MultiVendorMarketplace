package com.multivendor.marketplace.transfer.transfer;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface TransferRepository extends JpaRepository<Transfer, UUID> {

    /** A store's transfer; another store's is simply absent. */
    Optional<Transfer> findByIdAndVendorId(UUID id, UUID vendorId);

    Optional<Transfer> findByVendorIdAndRequestId(UUID vendorId, UUID requestId);

    /** Transfers made before fiscal-year references were numbered from this sequence (TR-000001); kept for them. */
    @Query(value = "select nextval('transfer_number_seq')", nativeQuery = true)
    long nextNumber();

    boolean existsByNumber(String number);
}
