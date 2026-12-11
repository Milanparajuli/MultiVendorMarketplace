package com.multivendor.marketplace.order.customer;

import com.multivendor.marketplace.order.address.Address;
import com.multivendor.marketplace.order.address.AddressRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What order-service holds about one customer: whether anything is still under way (before their account is
 * closed), forgetting what is not needed once it is, and everything to download (Nepal Privacy Act 2075). Orders,
 * returns and payments stay: tax law requires them.
 */
@Service
public class CustomerData {

    private final JdbcClient jdbc;
    private final AddressRepository addresses;

    public CustomerData(JdbcClient jdbc, AddressRepository addresses) {
        this.jdbc = jdbc;
        this.addresses = addresses;
    }

    /** Orders with a part not yet delivered or ended, money still owed back, or a return being handled. */
    @Transactional(readOnly = true)
    public int openOrders(UUID customerId) {
        return jdbc.sql("""
                        select count(*) from customer_orders o
                        where o.customer_id = :c
                          and (o.payment_status = 'OVERPAID'
                               or exists (select 1 from vendor_orders v where v.customer_order_id = o.id
                                          and v.status in ('AWAITING_ACCEPTANCE', 'ACCEPTED', 'DISPATCHED', 'DELIVERY_FAILED'))
                               or exists (select 1 from return_requests r where r.customer_order_id = o.id
                                          and r.status in ('REQUESTED', 'APPROVED')))""")
                .param("c", customerId).query(Integer.class).single();
    }

    /** The account was closed: addresses are soft-deleted; the cart and its reminders go. Idempotent. */
    @Transactional
    public void forget(UUID customerId) {
        List<Address> own = addresses.findByCustomerIdOrderByCreatedAtAsc(customerId);
        own.forEach(Address::clearDefault);
        addresses.flush();
        addresses.deleteAll(own);
        jdbc.sql("delete from cart_items where customer_id = :c").param("c", customerId).update();
        jdbc.sql("delete from cart_reminders where customer_id = :c").param("c", customerId).update();
    }

    /** The orders part of "download my data". */
    @Transactional(readOnly = true)
    public Map<String, Object> export(UUID customerId) {
        List<Map<String, Object>> orders = jdbc.sql("""
                        select o.id, o.order_number, o.placed_at, o.status, o.payment_method, o.payment_status, o.goods_subtotal,
                               o.discount_total, o.delivery_charge, o.total_payable, o.coupon_code, o.ship_recipient, o.ship_phone,
                               o.ship_province, o.ship_district, o.ship_city, o.ship_area, o.ship_landmark
                        from customer_orders o where o.customer_id = :c order by o.placed_at""")
                .param("c", customerId).query().listOfRows();
        List<Map<String, Object>> items = jdbc.sql("""
                        select o.order_number, v.order_number as part_number, v.vendor_name, v.status, i.sku, i.product_title,
                               i.variant_name, i.quantity, i.unit_price, i.discount_share
                        from order_items i join vendor_orders v on v.id = i.vendor_order_id
                        join customer_orders o on o.id = v.customer_order_id
                        where o.customer_id = :c order by o.placed_at, v.order_number""")
                .param("c", customerId).query().listOfRows();
        List<Map<String, Object>> returns = jdbc.sql("""
                        select r.id, o.order_number, r.status, r.quantity, r.reason, r.refund_amount, r.requested_at
                        from return_requests r join customer_orders o on o.id = r.customer_order_id
                        where r.customer_id = :c order by r.requested_at""")
                .param("c", customerId).query().listOfRows();
        List<Map<String, Object>> saved = jdbc.sql("""
                        select label, recipient_name, phone, province, district, city, area, landmark, latitude, longitude, is_default
                        from addresses where customer_id = :c and deleted_at is null order by created_at""")
                .param("c", customerId).query().listOfRows();
        return Map.of("addresses", saved, "orders", orders, "orderItems", items, "returns", returns);
    }
}
