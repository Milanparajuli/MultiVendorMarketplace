package com.multivendor.marketplace.order.orders;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface CustomerOrderRepository extends JpaRepository<CustomerOrder, UUID> {

    Optional<CustomerOrder> findByCustomerIdAndCheckoutId(UUID customerId, UUID checkoutId);

    Optional<CustomerOrder> findByIdAndCustomerId(UUID id, UUID customerId);

    Optional<CustomerOrder> findByOrderNumber(String orderNumber);

    @Query("select v.customerOrder.id from VendorOrder v where v.id = :vendorOrderId")
    Optional<UUID> findIdByVendorOrderId(@Param("vendorOrderId") UUID vendorOrderId);

    @Query(value = "select nextval('customer_order_number_seq')", nativeQuery = true)
    long nextOrderNumber();
}
