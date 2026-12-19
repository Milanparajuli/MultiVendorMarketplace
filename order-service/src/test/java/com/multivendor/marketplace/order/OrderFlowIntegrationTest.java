package com.multivendor.marketplace.order;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import com.multivendor.marketplace.order.client.CatalogClient;
import com.multivendor.marketplace.order.client.CatalogClient.VariantSnapshot;
import com.multivendor.marketplace.order.client.InventoryClient;
import com.multivendor.marketplace.order.client.PaymentClient;
import com.multivendor.marketplace.order.orders.OrderDeadlines;
import com.multivendor.marketplace.order.orders.OrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.multivendor.marketplace.shared.kernel.tenant.Feature;
import com.multivendor.marketplace.shared.kernel.tenant.Quota;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Guide chapters 6 and 7: Sita buys from three stores with a coupon, the stores accept, reject and ship, payment
 * arrives late or not at all, and the courier fails once before delivering.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(OrderTestSupport.class)
class OrderFlowIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JsonMapper json;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    OrderService orderService;
    @Autowired
    OrderDeadlines deadlines;
    @Autowired
    com.multivendor.marketplace.order.cart.CartReminders cartReminders;
    @MockitoBean
    CatalogClient catalog;
    @MockitoBean
    InventoryClient inventory;
    @MockitoBean
    PaymentClient payments;
    @MockitoBean
    VendorAccess access;

    final Map<UUID, VariantSnapshot> products = new ConcurrentHashMap<>();
    final Map<UUID, Integer> stock = new ConcurrentHashMap<>();
    final List<String> reserved = new ArrayList<>();

    final UUID sita = UUID.randomUUID();
    final UUID ram = UUID.randomUUID();
    final UUID handicrafts = UUID.randomUUID();
    final UUID tea = UUID.randomUUID();
    final UUID books = UUID.randomUUID();
    String sitaToken;
    String ramToken;
    String adminToken;
    String moderatorToken;
    String vendorToken;
    UUID bowl;
    UUID teaBox;
    UUID novel;

    @BeforeEach
    void setUp() {
        sitaToken = OrderTestSupport.userToken(sita, Role.CUSTOMER);
        ramToken = OrderTestSupport.userToken(ram, Role.CUSTOMER);
        adminToken = OrderTestSupport.userToken(UUID.randomUUID(), Role.ADMIN);
        moderatorToken = OrderTestSupport.userToken(UUID.randomUUID(), Role.MODERATOR);
        vendorToken = OrderTestSupport.userToken(UUID.randomUUID(), Role.CUSTOMER, Role.VENDOR_OWNER);
        bowl = product(handicrafts, "Himalayan Handicrafts", "Singing bowl", "4000.00", 10);
        teaBox = product(tea, "Ilam Tea House", "Tea gift box", "3000.00", 10);
        novel = product(books, "Kathmandu Books", "Novel", "2000.00", 10);
        given(catalog.snapshots(any())).willAnswer(inv -> {
            Collection<UUID> ids = inv.getArgument(0);
            return ApiResponse.ok(ids.stream().map(products::get).filter(java.util.Objects::nonNull).toList(), "ok");
        });
        given(inventory.availability(any())).willAnswer(inv -> {
            Collection<UUID> ids = inv.getArgument(0);
            return ApiResponse.ok(ids.stream().map(id -> new InventoryClient.Availability(id, stock.getOrDefault(id, 0))).toList(), "ok");
        });
        given(payments.methods()).willReturn(ApiResponse.ok(List.of("ESEWA", "KHALTI", "BANK_TRANSFER", "QR"), "ok"));
        given(inventory.reserve(any())).willAnswer(inv -> {
            InventoryClient.ReserveRequest request = inv.getArgument(0);
            synchronized (reserved) {
                reserved.add(request.reference());
            }
            return ApiResponse.ok((Object) Map.of("reference", request.reference()), "ok");
        });
        for (String permission : List.of(OrderService.VIEW, OrderService.PERMISSION, OrderService.RETURNS)) {
            given(access.require(any(), eq(permission))).willAnswer(inv -> CurrentUser.require().id());
        }
    }

    @Test
    void aNewMarketplaceIsSetUpWhenTenantServiceAnnouncesIt() throws Exception {
        com.multivendor.marketplace.shared.test.TenantProvisioningCheck.newMarketplaceIsSetUp(mvc, jdbc,
                OrderTestSupport.serviceToken("tenant-service", "internal events.deliver"), "customer_orders");
    }

    @Test
    void deliveryWithinTheCityIsPricedByDistanceForEachStorePart() throws Exception {
        // Handicrafts ships from Thamel, the bookshop from Patan; the tea house has not put a warehouse on the map.
        given(inventory.pickupPoints(any())).willReturn(ApiResponse.ok(List.of(
                new InventoryClient.PickupPoint(handicrafts, UUID.randomUUID(), new BigDecimal("27.7154"), new BigDecimal("85.3123")),
                new InventoryClient.PickupPoint(books, UUID.randomUUID(), new BigDecimal("27.6727"), new BigDecimal("85.3253"))), "ok"));
        String settings = "/api/v1/admin/delivery-settings";
        call(put(settings), sitaToken, distanceSettings()).andExpect(status().isForbidden());
        // A farther band may not be cheaper than a nearer one.
        Map<String, Object> cheaper = distanceSettings();
        cheaper.put("bands", List.of(Map.of("upToKm", 3, "charge", 100), Map.of("upToKm", 6, "charge", 50)));
        call(put(settings), adminToken, cheaper).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DELIVERY_SETTINGS_INVALID"));
        call(put(settings), adminToken, distanceSettings()).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mode").value("DISTANCE")).andExpect(jsonPath("$.data.bands", hasSize(3)));
        try {
            fillCart(sitaToken);
            UUID noPin = address(sitaToken);
            UUID baneshwor = pinnedAddress("27.6915", "85.3420");
            UUID pokhara = pinnedAddress("28.2096", "83.9856");

            // Without a pin the charge is not known, and the order cannot be placed.
            call(post("/api/v1/checkout/preview"), sitaToken, Map.of("addressId", noPin))
                    .andExpect(jsonPath("$.data.deliveryMode").value("DISTANCE"))
                    .andExpect(jsonPath("$.data.deliveryIssue").value("NEEDS_LOCATION"));
            call(post("/api/v1/orders"), sitaToken, place(UUID.randomUUID(), noPin, null, "CASH_ON_DELIVERY", "9000.00"))
                    .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("ADDRESS_LOCATION_REQUIRED"));
            // Pokhara is beyond the last band for the two stores on the map.
            call(post("/api/v1/checkout/preview"), sitaToken, Map.of("addressId", pokhara))
                    .andExpect(jsonPath("$.data.deliveryIssue").value("OUT_OF_AREA"));
            call(post("/api/v1/orders"), sitaToken, place(UUID.randomUUID(), pokhara, null, "CASH_ON_DELIVERY", "9000.00"))
                    .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("DELIVERY_OUT_OF_AREA"));

            // Baneshwor: Thamel is 3.95 km away in a straight line, 5.1 km by road (x1.30): Rs 150, but the bowl's
            // 4,000 reaches the free-delivery amount. Patan: 3.5 km, Rs 150. The tea house: the flat Rs 500.
            JsonNode preview = body(call(post("/api/v1/checkout/preview"), sitaToken, Map.of("addressId", baneshwor))
                    .andExpect(jsonPath("$.data.deliveryIssue").doesNotExist())
                    .andExpect(jsonPath("$.data.deliveryCharge").value(650.00))
                    .andExpect(jsonPath("$.data.total").value(9650.00)));
            Map<String, String> byStore = new HashMap<>();
            preview.get("data").get("stores").forEach(g -> byStore.put(g.get("vendorId").asString(),
                    g.get("deliveryCharge").decimalValue().setScale(2).toPlainString() + "@" + (g.get("distanceKm").isNull() ? "-" : g.get("distanceKm").asString())));
            assertThat(byStore).containsEntry(handicrafts.toString(), "0.00@5.1").containsEntry(books.toString(), "150.00@3.5")
                    .containsEntry(tea.toString(), "500.00@-");

            JsonNode order = body(call(post("/api/v1/orders"), sitaToken, place(UUID.randomUUID(), baneshwor, null, "CASH_ON_DELIVERY", "9650.00"))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.data.deliveryCharge").value(650.00))
                    .andExpect(jsonPath("$.data.totalPayable").value(9650.00)));
            UUID bookPart = partOf(order.get("data").get("vendorOrders"), books);
            order.get("data").get("vendorOrders").forEach(v -> {
                if (v.get("vendorId").asString().equals(books.toString())) {
                    assertThat(v.get("deliveryCharge").decimalValue()).isEqualByComparingTo("150");
                    assertThat(v.get("distanceKm").decimalValue()).isEqualByComparingTo("3.5");
                }
            });
            assertThat(jdbc.sql("select ship_latitude from customer_orders where id = :id")
                    .param("id", uuid(order.get("data").get("id"))).query(BigDecimal.class).single()).isEqualByComparingTo("27.6915");
            assertThat(bookPart).isNotNull();
        } finally {
            call(put(settings), adminToken, Map.of("mode", "FLAT", "roadFactor", 1.30, "bands", List.of())).andExpect(status().isOk());
        }
    }

    private Map<String, Object> distanceSettings() {
        return new HashMap<>(Map.of("mode", "DISTANCE", "roadFactor", 1.30, "freeOver", 3500, "bands",
                List.of(Map.of("upToKm", 3, "charge", 100), Map.of("upToKm", 6, "charge", 150), Map.of("upToKm", 10, "charge", 250))));
    }

    private UUID pinnedAddress(String latitude, String longitude) throws Exception {
        return uuid(body(call(post("/api/v1/addresses"), sitaToken, Map.of("recipientName", "Sita Sharma", "phone", "+9779812345678",
                "province", "Bagmati", "district", "Kathmandu", "city", "Kathmandu", "area", "Baneshwor-10", "makeDefault", false,
                "latitude", new BigDecimal(latitude), "longitude", new BigDecimal(longitude)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.latitude").value(Double.parseDouble(latitude)))).get("data").get("id"));
    }

    @Test
    void threeStoresOneCouponOneTotalAsInTheGuide() throws Exception {
        coupon("FEST" + suffix(), "PERCENT", "500", null);
        String code = lastCoupon;
        fillCart(sitaToken);
        UUID address = address(sitaToken);

        // Preview (guide 6.4/6.5): 9,000 of goods, 450 off spread 200/150/100, 500 delivery, 9,050 to pay.
        JsonNode preview = body(call(post("/api/v1/checkout/preview"), sitaToken, Map.of("couponCode", code.toLowerCase()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.goodsSubtotal").value(9000.00))
                .andExpect(jsonPath("$.data.discount").value(450.00))
                .andExpect(jsonPath("$.data.deliveryCharge").value(500.00))
                .andExpect(jsonPath("$.data.total").value(9050.00))
                .andExpect(jsonPath("$.data.stores", hasSize(3))));
        assertThat(shares(preview)).containsExactlyInAnyOrder("200.00", "150.00", "100.00");

        // A wrong expected total is refused: the customer must see the new figure first.
        UUID checkout = UUID.randomUUID();
        call(post("/api/v1/orders"), sitaToken, place(checkout, address, code, "ESEWA", "9500.00"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRICE_CHANGED"));

        JsonNode order = body(call(post("/api/v1/orders"), sitaToken, place(checkout, address, code, "ESEWA", "9050.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.message").value("Order placed."))
                .andExpect(jsonPath("$.data.status").value("PLACED"))
                .andExpect(jsonPath("$.data.paymentStatus").value("UNPAID"))
                .andExpect(jsonPath("$.data.totalPayable").value(9050.00))
                .andExpect(jsonPath("$.data.vendorOrders", hasSize(3)))
                .andExpect(jsonPath("$.data.customerId").doesNotExist())
                .andExpect(jsonPath("$.data.vendorOrders[0].items[0].commissionRateBps").doesNotExist()));
        UUID orderId = uuid(order.get("data").get("id"));
        String number = order.get("data").get("orderNumber").asString();
        // The Nepal fiscal year and a random code: 2083-84-K7Q2M9.
        assertThat(number).matches(com.multivendor.marketplace.shared.kernel.time.FiscalReference.FORMAT.pattern())
                .startsWith(com.multivendor.marketplace.shared.kernel.time.NepalFiscalYear.code(
                        java.time.LocalDate.now(com.multivendor.marketplace.shared.kernel.time.NepalFiscalYear.NEPAL)) + "-");
        assertThat(order.get("data").get("vendorOrders").get(0).get("orderNumber").asString()).isEqualTo(number + "-A");
        // The number is inventory's reservation reference: it must pass inventory-service's InventoryDtos.REFERENCE.
        assertThat(number).matches("^[A-Za-z0-9][A-Za-z0-9._:/-]{2,99}$");

        // A double click returns the same order, no second reservation, and the cart is now empty.
        call(post("/api/v1/orders"), sitaToken, place(checkout, address, code, "ESEWA", "9050.00"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(orderId.toString()));
        assertThat(reserved).filteredOn(number::equals).hasSize(1);
        call(get("/api/v1/cart"), sitaToken, null).andExpect(jsonPath("$.data.stores", hasSize(0)));

        // Coupon was used once per customer: the next order cannot use it again.
        fillCart(sitaToken);
        call(post("/api/v1/checkout/preview"), sitaToken, Map.of("couponCode", code))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("COUPON_ALREADY_USED"));

        // Ram cannot see Sita's order; the store sees no contact details.
        call(get("/api/v1/orders/" + orderId), ramToken, null).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        JsonNode parts = order.get("data").get("vendorOrders");
        UUID bowlPart = partOf(parts, handicrafts);
        UUID teaPart = partOf(parts, tea);
        UUID bookPart = partOf(parts, books);
        call(get(sale(handicrafts, bowlPart)), vendorToken, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].commissionRateBps").value(1000))
                // The marketplace pays for its coupon: the store is paid on 4,000, not on 3,800.
                .andExpect(jsonPath("$.data.earningGoods").value(4000.00))
                .andExpect(jsonPath("$.data.commission").value(400.00))
                .andExpect(jsonPath("$.data.shippingAddress").doesNotExist());
        call(get(sale(tea, bowlPart)), vendorToken, null).andExpect(status().isNotFound());
        call(get("/api/v1/sales/vendors/" + handicrafts + "/orders"), vendorToken, null)
                .andExpect(jsonPath("$.data.content[?(@.id=='" + bowlPart + "')].sellerAmount").value(3600.00));

        // The tea house rejects: the total drops by its 3,000 less its 150 share.
        call(post(sale(tea, teaPart) + "/reject"), vendorToken, Map.of("reason", "The tea boxes were damaged."))
                .andExpect(jsonPath("$.data.status").value("REJECTED"));
        call(get("/api/v1/orders/" + orderId), sitaToken, null)
                .andExpect(jsonPath("$.data.status").value("PARTIALLY_CANCELLED"))
                .andExpect(jsonPath("$.data.totalPayable").value(6200.00));
        assertThat(stockReleased(number)).isEqualTo(1);

        // A prepaid order cannot be accepted before it is fully paid, and is not timed out for that.
        call(get(sale(handicrafts, bowlPart)), vendorToken, null).andExpect(jsonPath("$.data.awaitingPayment").value(true));
        call(post(sale(handicrafts, bowlPart) + "/accept"), vendorToken, null)
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PAYMENT_REQUIRED_BEFORE_ACCEPTANCE"));
        jdbc.sql("update vendor_orders set acceptance_due_at = acceptance_due_at - interval '23 hours' where id = :id")
                .param("id", bowlPart).update();
        jdbc.sql("update customer_orders set placed_at = placed_at - interval '23 hours' where id = :id").param("id", orderId).update();

        // Payment totals arrive out of order: the older total never overwrites the newer one.
        orderService.paymentsChanged(orderId, new BigDecimal("6200.00"), BigDecimal.ZERO, 2);
        orderService.paymentsChanged(orderId, new BigDecimal("3000.00"), BigDecimal.ZERO, 1);
        orderService.paymentsChanged(orderId, new BigDecimal("6200.00"), BigDecimal.ZERO, 2);
        call(get("/api/v1/orders/" + orderId), sitaToken, null).andExpect(jsonPath("$.data.paymentStatus").value("PAID"))
                .andExpect(jsonPath("$.data.balanceDue").value(0));
        assertThat(events("order.payment-completed", orderId)).isEqualTo(1);
        assertThat(events("order.ready-for-stores", orderId)).isEqualTo(1);
        // The store gets its whole time to accept from the payment on.
        assertThat(jdbc.sql("select acceptance_due_at > now() + interval '23 hours' from vendor_orders where id = :id")
                .param("id", bowlPart).query(Boolean.class).single()).isTrue();
        call(post(sale(handicrafts, bowlPart) + "/accept"), vendorToken, null).andExpect(jsonPath("$.data.readyToShip").value(true));
        // The rejected part's money goes back; what is left still covers the order, so it can ship.
        orderService.paymentsChanged(orderId, new BigDecimal("9200.00"), BigDecimal.ZERO, 3);
        assertThat(events("order.refund-due", orderId)).isEqualTo(1);
        orderService.paymentsChanged(orderId, new BigDecimal("9200.00"), new BigDecimal("3000.00"), 4);

        call(post(sale(handicrafts, bowlPart) + "/dispatch"), vendorToken, null).andExpect(jsonPath("$.data.status").value("DISPATCHED"));
        // Once something has left, the customer can no longer cancel the whole order.
        call(post("/api/v1/orders/" + orderId + "/cancel"), sitaToken, Map.of("reason", "Changed my mind."))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("ORDER_NOT_CANCELLABLE"));

        // Delivery needs proof; a failed attempt needs a reason and who pays for it; then a reattempt succeeds.
        String delivery = "/api/v1/admin/orders/vendor-orders/" + bowlPart;
        call(post(delivery + "/delivery"), moderatorToken, Map.of("outcome", "DELIVERED"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        call(post(delivery + "/delivery"), vendorToken, Map.of("outcome", "FAILED", "failureReason", "CUSTOMER_UNREACHABLE",
                "costBorneBy", "CUSTOMER")).andExpect(status().isForbidden());
        call(post(delivery + "/delivery"), moderatorToken, Map.of("outcome", "FAILED", "failureReason", "CUSTOMER_UNREACHABLE",
                "costBorneBy", "CUSTOMER")).andExpect(jsonPath("$.data.vendorOrders[?(@.id=='" + bowlPart + "')].status").value("DELIVERY_FAILED"));
        call(post(delivery + "/reattempt"), moderatorToken, null);
        call(post(delivery + "/delivery"), moderatorToken, Map.of("outcome", "DELIVERED", "proofType", "CUSTOMER_CONFIRMATION",
                "proofReference", "OTP 4821")).andExpect(jsonPath("$.data.vendorOrders[?(@.id=='" + bowlPart + "')].deliveryAttempts").value(2));

        // The book store never answers: the acceptance deadline cancels its part.
        jdbc.sql("update vendor_orders set acceptance_due_at = now() - interval '1 minute' where id = :id").param("id", bookPart).update();
        assertThat(deadlines.runOnce()).isGreaterThanOrEqualTo(1);
        JsonNode done = body(call(get("/api/v1/admin/orders/" + orderId), moderatorToken, null)
                .andExpect(jsonPath("$.data.status").value("DELIVERED"))
                .andExpect(jsonPath("$.data.totalPayable").value(4300.00))
                .andExpect(jsonPath("$.data.paymentStatus").value("OVERPAID"))
                .andExpect(jsonPath("$.data.refundDue").value(1900.00)));
        assertThat(done.get("data").get("history").size()).isGreaterThan(6);

        // Every step of the bowl's part was announced for the customer and store, in order; the book store's
        // silence too, by the system.
        List<String> steps = jdbc.sql("""
                        select payload ->> 'status' from outbox_events
                        where event_type = 'order.vendor-order-status-changed' and aggregate_id = :id order by occurred_at, id""")
                .param("id", bowlPart.toString()).query(String.class).list();
        assertThat(steps).containsExactly("ACCEPTED", "DISPATCHED", "DELIVERY_FAILED", "DISPATCHED", "DELIVERED");
        assertThat(jdbc.sql("""
                        select payload ->> 'by' from outbox_events
                        where event_type = 'order.vendor-order-status-changed' and aggregate_id = :id""")
                .param("id", bookPart.toString()).query(String.class).single()).isEqualTo("SYSTEM");
        assertThat(jdbc.sql("select jsonb_array_length(payload -> 'vendorOrders') from outbox_events where event_type = 'order.placed' and aggregate_id = :id")
                .param("id", orderId.toString()).query(Integer.class).single()).isEqualTo(3);

        // History cannot be rewritten, even by the service's own database user.
        assertThatThrownBy(() -> jdbc.sql("update order_status_history set reason = 'edited'").update()).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.sql("delete from delivery_events").update()).hasMessageContaining("append-only");
    }

    @Test
    void leftCartsAreRemindedOncePerChangeUnlessTheCustomerOrderedSince() throws Exception {
        UUID hari = UUID.randomUUID();
        UUID gita = UUID.randomUUID();
        UUID fresh = UUID.randomUUID();
        String hariToken = OrderTestSupport.userToken(hari, Role.CUSTOMER);
        String gitaToken = OrderTestSupport.userToken(gita, Role.CUSTOMER);
        call(post("/api/v1/cart/items"), hariToken, Map.of("variantId", novel, "quantity", 2)).andExpect(status().isOk());
        call(post("/api/v1/cart/items"), OrderTestSupport.userToken(fresh, Role.CUSTOMER), Map.of("variantId", novel, "quantity", 1))
                .andExpect(status().isOk());
        // Gita orders now, then puts something back in her cart: that cart is older than her order.
        UUID address = address(gitaToken);
        call(post("/api/v1/cart/items"), gitaToken, Map.of("variantId", novel, "quantity", 1)).andExpect(status().isOk());
        call(post("/api/v1/orders"), gitaToken, place(UUID.randomUUID(), address, null, "CASH_ON_DELIVERY", "2500.00")).andExpect(status().isCreated());
        call(post("/api/v1/cart/items"), gitaToken, Map.of("variantId", teaBox, "quantity", 1)).andExpect(status().isOk());
        backdateCart(hari, 4);
        backdateCart(gita, 4);

        cartReminders.batch();
        cartReminders.batch();
        assertThat(cartReminders(hari)).isEqualTo(1);
        assertThat(cartReminders(gita)).isZero();
        assertThat(cartReminders(fresh)).isZero();
        JsonNode payload = json.readTree(jdbc.sql("select payload::text from outbox_events where event_type = 'order.cart-abandoned' and payload ->> 'customerId' = :c")
                .param("c", hari.toString()).query(String.class).single());
        assertThat(payload.get("items").asInt()).isEqualTo(2);
        assertThat(payload.get("subtotal").decimalValue()).isEqualByComparingTo("4000.00");

        // Hari changes his cart and leaves again: a new reminder.
        call(post("/api/v1/cart/items"), hariToken, Map.of("variantId", teaBox, "quantity", 1)).andExpect(status().isOk());
        backdateCart(hari, 3.5);
        cartReminders.batch();
        assertThat(cartReminders(hari)).isEqualTo(2);
    }

    private void backdateCart(UUID customer, double hours) {
        jdbc.sql("update cart_items set updated_at = now() - make_interval(secs => :s), added_at = now() - make_interval(secs => :s) where customer_id = :c")
                .param("s", hours * 3600).param("c", customer).update();
    }

    private long cartReminders(UUID customer) {
        return jdbc.sql("select count(*) from outbox_events where event_type = 'order.cart-abandoned' and payload ->> 'customerId' = :c")
                .param("c", customer.toString()).query(Long.class).single();
    }

    @Test
    void storesPrintLabelsOnceAcceptedAndTheDeliveryChargeIsCollectedOnce() throws Exception {
        UUID shopper = UUID.randomUUID();
        String token = OrderTestSupport.userToken(shopper, Role.CUSTOMER);
        fillCart(token);
        UUID address = address(token);
        JsonNode order = body(call(post("/api/v1/orders"), token, place(UUID.randomUUID(), address, null, "CASH_ON_DELIVERY", "9500.00"))
                .andExpect(status().isCreated())).get("data");
        Map<UUID, UUID> parts = new HashMap<>();
        order.get("vendorOrders").forEach(p -> parts.put(uuid(p.get("vendorId")), uuid(p.get("id"))));

        String labels = "/api/v1/sales/vendors/" + books + "/orders/labels";
        call(get(labels).param("ids", parts.get(books).toString()), vendorToken, null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LABEL_NOT_AVAILABLE"));
        call(get(labels).param("ids", parts.get(tea).toString()), vendorToken, null)
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));   // another store's order

        BigDecimal delivery = BigDecimal.ZERO;
        BigDecimal collected = BigDecimal.ZERO;
        for (UUID vendor : List.of(handicrafts, tea, books)) {
            call(post(sale(vendor, parts.get(vendor)) + "/accept"), vendorToken, null).andExpect(status().isOk());
            JsonNode label = body(call(get("/api/v1/sales/vendors/" + vendor + "/orders/labels").param("ids", parts.get(vendor).toString()),
                    vendorToken, null).andExpect(status().isOk())).get("data").get(0);
            assertThat(label.get("shipTo").get("phone").asString()).isEqualTo("+9779812345678");
            assertThat(label.get("cashOnDelivery").asBoolean()).isTrue();
            delivery = delivery.add(label.get("collectDelivery").decimalValue());
            collected = collected.add(label.get("collectAmount").decimalValue());
        }
        assertThat(delivery).isEqualByComparingTo("500.00");
        assertThat(collected).isEqualByComparingTo("9500.00");
        assertThat(jdbc.sql("select count(*) from audit_log where action = 'SHIPPING_LABEL_PRINTED' and entity_id = :id")
                .param("id", parts.get(books).toString()).query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void unpaidPrepaidOrderIsCancelledAtTheDeadlineButCashOnDeliveryIsNot() throws Exception {
        UUID address = address(ramToken);
        call(post("/api/v1/cart/items"), ramToken, Map.of("variantId", novel, "quantity", 1)).andExpect(status().isOk());
        JsonNode prepaid = body(call(post("/api/v1/orders"), ramToken, place(UUID.randomUUID(), address, null, "KHALTI", "2500.00"))
                .andExpect(status().isCreated()));
        call(post("/api/v1/cart/items"), ramToken, Map.of("variantId", novel, "quantity", 1));
        JsonNode cod = body(call(post("/api/v1/orders"), ramToken, place(UUID.randomUUID(), address, null, "CASH_ON_DELIVERY", "2500.00"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.paymentDueAt").doesNotExist()));
        UUID prepaidId = uuid(prepaid.get("data").get("id"));
        UUID codId = uuid(cod.get("data").get("id"));

        // Cash on delivery can ship once accepted, without payment.
        UUID codPart = uuid(cod.get("data").get("vendorOrders").get(0).get("id"));
        call(post(sale(books, codPart) + "/accept"), vendorToken, null).andExpect(jsonPath("$.data.readyToShip").value(true));

        // The deadline passes. (Cash on delivery has none: the database refuses to give it one.)
        assertThatThrownBy(() -> jdbc.sql("update customer_orders set payment_due_at = now() where id = :id").param("id", codId).update())
                .hasMessageContaining("check constraint");
        jdbc.sql("update customer_orders set payment_due_at = now() - interval '1 minute' where id = :id").param("id", prepaidId).update();
        deadlines.runOnce();
        call(get("/api/v1/orders/" + prepaidId), ramToken, null).andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelReason").value("Payment was not received in time."))
                .andExpect(jsonPath("$.data.totalPayable").value(0));
        call(get("/api/v1/orders/" + codId), ramToken, null).andExpect(jsonPath("$.data.status").value("CONFIRMED"));
        assertThat(stockReleased(prepaid.get("data").get("orderNumber").asString())).isEqualTo(1);

        // A cancelled order cannot be cancelled again, and payments arriving afterwards are only recorded.
        call(post("/api/v1/orders/" + prepaidId + "/cancel"), ramToken, Map.of("reason", "Too late now."))
                .andExpect(status().isUnprocessableEntity());
        orderService.paymentsChanged(prepaidId, new BigDecimal("2500.00"), BigDecimal.ZERO, 1);
        call(get("/api/v1/orders/" + prepaidId), ramToken, null).andExpect(jsonPath("$.data.paymentStatus").value("OVERPAID"))
                .andExpect(jsonPath("$.data.refundDue").value(2500.00));
    }

    @Test
    void deliveredItemsCanBeReturnedWithinTheirWindowAndLowerWhatTheOrderOwes() throws Exception {
        UUID address = address(ramToken);
        call(post("/api/v1/cart/items"), ramToken, Map.of("variantId", novel, "quantity", 3)).andExpect(status().isOk());
        JsonNode placed = body(call(post("/api/v1/orders"), ramToken, place(UUID.randomUUID(), address, null, "CASH_ON_DELIVERY", "6500.00"))
                .andExpect(status().isCreated()));
        UUID orderId = uuid(placed.get("data").get("id"));
        UUID part = uuid(placed.get("data").get("vendorOrders").get(0).get("id"));
        Map<String, Object> two = Map.of("vendorOrderId", part, "variantId", novel, "quantity", 2, "reason", "DAMAGED", "details", "Torn cover.");

        // Not before delivery.
        call(post("/api/v1/orders/returns"), ramToken, two).andExpect(jsonPath("$.code").value("RETURN_NOT_ALLOWED"));
        call(post(sale(books, part) + "/accept"), vendorToken, null);
        call(post(sale(books, part) + "/dispatch"), vendorToken, null);
        call(post("/api/v1/admin/orders/vendor-orders/" + part + "/delivery"), moderatorToken,
                Map.of("outcome", "DELIVERED", "proofType", "CUSTOMER_CONFIRMATION", "proofReference", "OTP 1111")).andExpect(status().isOk());

        // Only the buyer; never more units than were delivered.
        call(post("/api/v1/orders/returns"), sitaToken, two).andExpect(status().isNotFound());
        JsonNode requested = body(call(post("/api/v1/orders/returns"), ramToken, two).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data[0].status").value("REQUESTED"))
                .andExpect(jsonPath("$.data[0].refundAmount").value(4000.00))
                .andExpect(jsonPath("$.data[0].productTitle").value("Novel")));
        UUID damaged = uuid(requested.get("data").get(0).get("id"));
        call(post("/api/v1/orders/returns"), ramToken, Map.of("vendorOrderId", part, "variantId", novel, "quantity", 2, "reason", "OTHER"))
                .andExpect(jsonPath("$.code").value("RETURN_QUANTITY_EXCEEDED"));
        JsonNode second = body(call(post("/api/v1/orders/returns"), ramToken,
                Map.of("vendorOrderId", part, "variantId", novel, "quantity", 1, "reason", "CHANGED_MIND")).andExpect(status().isCreated()));
        UUID changedMind = uuid(second.get("data").get(0).get("id"));
        call(post("/api/v1/orders/returns/" + changedMind + "/cancel"), ramToken, null).andExpect(status().isOk());
        call(post("/api/v1/orders/returns/" + changedMind + "/cancel"), ramToken, null).andExpect(jsonPath("$.code").value("INVALID_RETURN_TRANSITION"));

        // The store decides, then records what arrived; a rejection needs a reason.
        String store = "/api/v1/sales/vendors/" + books + "/returns/";
        call(post(store + damaged + "/reject"), vendorToken, Map.of()).andExpect(status().isBadRequest());
        call(post(store + damaged + "/received"), vendorToken, Map.of("resaleable", false)).andExpect(jsonPath("$.code").value("INVALID_RETURN_TRANSITION"));
        call(post(store + damaged + "/approve"), vendorToken, null).andExpect(status().isOk());
        call(post("/api/v1/sales/vendors/" + tea + "/returns/" + damaged + "/received"), vendorToken, Map.of("resaleable", false))
                .andExpect(jsonPath("$.code").value("RETURN_NOT_FOUND"));
        call(post(store + damaged + "/received"), vendorToken, Map.of("resaleable", false)).andExpect(status().isOk());
        org.mockito.Mockito.verify(inventory).recordReturn(new InventoryClient.ReturnRequest("RET-" + damaged, novel, 2, false));

        // The order now owes 4,000 less; once the cash is in, that shows as a refund due.
        call(get("/api/v1/orders/" + orderId), ramToken, null).andExpect(jsonPath("$.data.totalPayable").value(2500.00));
        orderService.paymentsChanged(orderId, new BigDecimal("6500.00"), BigDecimal.ZERO, 1);
        call(get("/api/v1/admin/orders/" + orderId), moderatorToken, null).andExpect(jsonPath("$.data.refundDue").value(4000.00));
        assertThat(events("order.refund-due", orderId)).isEqualTo(1);
        call(get("/api/v1/admin/orders/returns").param("status", "RECEIVED"), moderatorToken, null)
                .andExpect(jsonPath("$.data.content[?(@.id=='" + damaged + "')].resaleable").value(false));
        call(get("/api/v1/sales/vendors/" + books + "/returns"), vendorToken, null).andExpect(status().isOk());
        call(get("/api/v1/orders/returns").param("orderId", orderId.toString()), ramToken, null)
                .andExpect(jsonPath("$.data", org.hamcrest.Matchers.hasSize(2)));

        // Finance and accounting get the money split: the delivered line with its commission, then each return's share.
        BigDecimal lineCommission = jdbc.sql("""
                select (payload -> 'lines' -> 0 ->> 'commission')::numeric from outbox_events
                where event_type = 'order.vendor-order-delivered' and aggregate_id = :id""").param("id", part.toString()).query(BigDecimal.class).single();
        int rate = jdbc.sql("select commission_rate_bps from order_items where vendor_order_id = :id").param("id", part).query(Integer.class).single();
        assertThat(lineCommission).isEqualByComparingTo(new BigDecimal("6000.00").multiply(BigDecimal.valueOf(rate))
                .divide(BigDecimal.valueOf(10_000), 2, java.math.RoundingMode.HALF_UP));
        JsonNode back = body(call(post("/api/v1/orders/returns"), ramToken,
                Map.of("vendorOrderId", part, "variantId", novel, "quantity", 1, "reason", "WRONG_ITEM")).andExpect(status().isCreated()));
        UUID last = uuid(back.get("data").get(0).get("id"));
        call(post(store + last + "/approve"), vendorToken, null).andExpect(status().isOk());
        call(post(store + last + "/received"), vendorToken, Map.of("resaleable", true)).andExpect(status().isOk());
        var returned = jdbc.sql("""
                select (payload ->> 'quantity')::int as units, (payload ->> 'goodsAmount')::numeric as goods,
                       (payload ->> 'refundAmount')::numeric as refund, (payload ->> 'commissionAmount')::numeric as commission
                from outbox_events where event_type = 'order.return-received' and payload ->> 'vendorOrderId' = :id order by occurred_at, id""")
                .param("id", part.toString()).query((rs, n) -> new BigDecimal[]{rs.getBigDecimal("units"), rs.getBigDecimal("goods"),
                        rs.getBigDecimal("refund"), rs.getBigDecimal("commission")}).list();
        assertThat(returned).hasSize(2);
        assertThat(returned.get(0)[1]).isEqualByComparingTo("4000.00");
        assertThat(returned.get(0)[2]).isEqualByComparingTo("4000.00");
        // Every unit back: the reversed commission adds up to the line's, to the paisa.
        assertThat(returned.get(0)[3].add(returned.get(1)[3])).isEqualByComparingTo(lineCommission);

        // Finance checks the store's payout against what the customer bought: each line, its commission, what came back.
        call(get("/api/v1/admin/orders/vendor-order-items").param("ids", part.toString()), ramToken, null).andExpect(status().isForbidden());
        call(get("/api/v1/admin/orders/vendor-order-items").param("ids", part.toString()), adminToken, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].vendorOrderId").value(part.toString()))
                .andExpect(jsonPath("$.data[0].paymentMethod").value("CASH_ON_DELIVERY"))
                .andExpect(jsonPath("$.data[0].items[0].quantity").value(3))
                .andExpect(jsonPath("$.data[0].items[0].returnedQuantity").value(3))
                .andExpect(jsonPath("$.data[0].items[0].commission").value(lineCommission.doubleValue()));

        // After the window closes, no new requests.
        jdbc.sql("update order_items set return_window_ends_at = now() - interval '1 minute' where vendor_order_id = :id").param("id", part).update();
        call(post("/api/v1/orders/returns"), ramToken, Map.of("vendorOrderId", part, "variantId", novel, "quantity", 1, "reason", "OTHER"))
                .andExpect(jsonPath("$.code").value("RETURN_NOT_ALLOWED"));
    }

    @Test
    void aReportedBankTransferHoldsTheOrderOnceWhileStaffVerifyIt() throws Exception {
        UUID address = address(ramToken);
        call(post("/api/v1/cart/items"), ramToken, Map.of("variantId", novel, "quantity", 1)).andExpect(status().isOk());
        JsonNode placed = body(call(post("/api/v1/orders"), ramToken, place(UUID.randomUUID(), address, null, "BANK_TRANSFER", "2500.00"))
                .andExpect(status().isCreated()));
        UUID orderId = uuid(placed.get("data").get("id"));
        String number = placed.get("data").get("orderNumber").asString();
        String hold = "/internal/v1/orders/" + orderId + "/payment-verification";
        String payments = OrderTestSupport.serviceToken("payment-service", "internal orders.read orders.payment-hold");
        given(inventory.extend(eq(number), any())).willReturn(ApiResponse.ok((Object) Map.of("reference", number), "ok"));

        // Ten minutes left; the customer reports a transfer: the order waits the verification window (48 hours).
        jdbc.sql("update customer_orders set payment_due_at = now() + interval '10 minutes' where id = :id").param("id", orderId).update();
        call(post(hold), OrderTestSupport.serviceToken("payment-service", "internal orders.read"), null).andExpect(status().isForbidden());
        call(post(hold), payments, null).andExpect(status().isOk());
        Instant due = paymentDue(orderId);
        assertThat(due).isBetween(Instant.now().plus(java.time.Duration.ofHours(47)), Instant.now().plus(java.time.Duration.ofHours(49)));
        // The stock is held as long, plus the grace.
        org.mockito.ArgumentCaptor<InventoryClient.ExtendRequest> until = org.mockito.ArgumentCaptor.forClass(InventoryClient.ExtendRequest.class);
        org.mockito.Mockito.verify(inventory).extend(eq(number), until.capture());
        assertThat(until.getValue().until()).isEqualTo(due.plus(java.time.Duration.ofHours(1)));

        // Once per order: reporting again changes nothing (fake reports cannot hold stock for ever).
        call(post(hold), payments, null).andExpect(status().isOk());
        assertThat(paymentDue(orderId)).isEqualTo(due);
        org.mockito.Mockito.verify(inventory, org.mockito.Mockito.times(1)).extend(eq(number), any());
        deadlines.runOnce();
        call(get("/api/v1/orders/" + orderId), ramToken, null).andExpect(jsonPath("$.data.status").value("PLACED"));

        // Verified: paid. Nothing left to pay afterwards.
        orderService.paymentsChanged(orderId, new BigDecimal("2500.00"), BigDecimal.ZERO, 1);
        call(post(hold), payments, null).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORDER_NOT_PAYABLE"));

        // Too late: the deadline has passed, or the stock is no longer held.
        call(post("/api/v1/cart/items"), ramToken, Map.of("variantId", novel, "quantity", 1));
        JsonNode late = body(call(post("/api/v1/orders"), ramToken, place(UUID.randomUUID(), address, null, "QR", "2500.00")));
        UUID lateId = uuid(late.get("data").get("id"));
        jdbc.sql("update customer_orders set payment_due_at = now() - interval '1 second' where id = :id").param("id", lateId).update();
        call(post("/internal/v1/orders/" + lateId + "/payment-verification"), payments, null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PAYMENT_DEADLINE_PASSED"));
        jdbc.sql("update customer_orders set payment_due_at = now() + interval '1 hour' where id = :id").param("id", lateId).update();
        String lateNumber = late.get("data").get("orderNumber").asString();
        given(inventory.extend(eq(lateNumber), any())).willThrow(new com.multivendor.marketplace.shared.kernel.error.BusinessException(
                new com.multivendor.marketplace.shared.kernel.error.SimpleErrorCode("RESERVATION_EXPIRED", org.springframework.http.HttpStatus.CONFLICT,
                        "The items are no longer held for this order."), "The items are no longer held for this order.", List.of()));
        call(post("/internal/v1/orders/" + lateId + "/payment-verification"), payments, null)
                .andExpect(jsonPath("$.code").value("PAYMENT_DEADLINE_PASSED"));
        assertThat(paymentDue(lateId)).isBefore(Instant.now().plus(java.time.Duration.ofHours(2)));

        // Cash on delivery has no deadline to extend.
        call(post("/api/v1/cart/items"), ramToken, Map.of("variantId", novel, "quantity", 1));
        UUID cod = uuid(body(call(post("/api/v1/orders"), ramToken, place(UUID.randomUUID(), address, null, "CASH_ON_DELIVERY", "2500.00")))
                .get("data").get("id"));
        call(post("/internal/v1/orders/" + cod + "/payment-verification"), payments, null).andExpect(jsonPath("$.code").value("ORDER_NOT_PAYABLE"));
    }

    private Instant paymentDue(UUID orderId) {
        return jdbc.sql("select payment_due_at from customer_orders where id = :id").param("id", orderId)
                .query(java.sql.Timestamp.class).single().toInstant();
    }

    @Test
    void cartAndCheckoutRefuseWhatCannotBeSold() throws Exception {
        String token = OrderTestSupport.userToken(UUID.randomUUID(), Role.CUSTOMER);
        UUID address = address(token);
        call(post("/api/v1/orders"), token, place(UUID.randomUUID(), address, null, "ESEWA", "0"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("CART_EMPTY"));
        call(post("/api/v1/cart/items"), token, Map.of("variantId", UUID.randomUUID(), "quantity", 1))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PRODUCT_UNAVAILABLE"));
        call(post("/api/v1/cart/items"), token, Map.of("variantId", bowl, "quantity", 101))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("quantity"));

        // More than is in stock: the cart says so and checkout refuses.
        call(post("/api/v1/cart/items"), token, Map.of("variantId", bowl, "quantity", 11))
                .andExpect(jsonPath("$.data.stores[0].lines[0].issue").value("INSUFFICIENT_STOCK"))
                .andExpect(jsonPath("$.data.blocked").value(true));
        call(post("/api/v1/orders"), token, place(UUID.randomUUID(), address, null, "ESEWA", "44500.00"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INSUFFICIENT_STOCK"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Only 10 of ")));

        // The price went up after it was added: shown in the cart, and the old total is refused.
        call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/cart/items/" + bowl), token,
                Map.of("quantity", 1));
        VariantSnapshot s = products.get(bowl);
        products.put(bowl, new VariantSnapshot(s.variantId(), s.productId(), s.vendorId(), s.vendorName(), s.sku(), s.productTitle(),
                s.variantName(), new BigDecimal("4200.00"), s.imageUrl(), s.categoryId(), s.commissionRateBps(), s.returnWindowDays(), true, s.categoryPath()));
        call(get("/api/v1/cart"), token, null).andExpect(jsonPath("$.data.stores[0].lines[0].issue").value("PRICE_CHANGED"))
                .andExpect(jsonPath("$.data.stores[0].lines[0].priceAtAdd").value(4000.00));
        call(post("/api/v1/orders"), token, place(UUID.randomUUID(), address, null, "ESEWA", "4500.00"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRICE_CHANGED"));
        call(post("/api/v1/orders"), token, place(UUID.randomUUID(), address, null, "ESEWA", "4700.00"))
                .andExpect(status().isCreated());

        // Someone else's address cannot be used.
        call(post("/api/v1/cart/items"), token, Map.of("variantId", novel, "quantity", 1));
        call(post("/api/v1/orders"), token, place(UUID.randomUUID(), address(sitaToken), null, "ESEWA", "2500.00"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ADDRESS_NOT_FOUND"));

        // The product is taken off sale while in the cart.
        products.remove(novel);
        call(post("/api/v1/orders"), token, place(UUID.randomUUID(), address, null, "ESEWA", "2500.00"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PRODUCT_UNAVAILABLE"));
        call(delete("/api/v1/cart/items/" + novel), token, null).andExpect(status().isOk());
    }

    @Test
    void aSignedOutShoppersCartIsPricedAndMovesIntoTheAccountOnSignIn() throws Exception {
        // Priced without signing in: duplicates combined, unknown items flagged, a changed price reported.
        var guest = Map.of("items", java.util.List.of(
                Map.of("variantId", novel, "quantity", 1, "priceAtAdd", "2400.00"),
                Map.of("variantId", novel, "quantity", 1),
                Map.of("variantId", UUID.randomUUID(), "quantity", 1)));
        mvc.perform(post("/api/v1/cart/guest-quote").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(guest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.itemCount").value(3))
                .andExpect(jsonPath("$.data.stores[0].lines[0].quantity").value(2))
                .andExpect(jsonPath("$.data.stores[0].lines[0].issue").value("PRICE_CHANGED"))
                .andExpect(jsonPath("$.data.stores[1].lines[0].issue").value("UNAVAILABLE"));
        mvc.perform(post("/api/v1/cart/guest-quote").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("items", java.util.List.of(Map.of("variantId", novel, "quantity", 101))))))
                .andExpect(status().isBadRequest());
        // Merging needs an account; the account keeps the larger quantity and leaves out what cannot be sold.
        mvc.perform(post("/api/v1/cart/merge").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(guest)))
                .andExpect(status().isUnauthorized());
        String token = OrderTestSupport.userToken(UUID.randomUUID(), Role.CUSTOMER);
        call(post("/api/v1/cart/items"), token, Map.of("variantId", novel, "quantity", 3));
        call(post("/api/v1/cart/merge"), token, guest).andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("1 item could not be added: no longer on sale, or your cart is full."))
                .andExpect(jsonPath("$.data.itemCount").value(3));
        call(post("/api/v1/cart/merge"), token, Map.of("items", java.util.List.of(Map.of("variantId", bowl, "quantity", 2))))
                .andExpect(jsonPath("$.message").value("Your cart is saved to your account."))
                .andExpect(jsonPath("$.data.itemCount").value(5));
    }

    @Test
    void aFestivalDiscountTakesItsCategoriesDownAndTheMarketplacePaysForIt() throws Exception {
        // Its own category, so the discount cannot touch other tests' products.
        String category = "fest" + suffix().toLowerCase();
        UUID phone = product(handicrafts, "Handicrafts", "Phone", "1999.00", 5);
        VariantSnapshot s = products.get(phone);
        products.put(phone, new VariantSnapshot(s.variantId(), s.productId(), s.vendorId(), s.vendorName(), s.sku(), s.productTitle(),
                s.variantName(), s.price(), s.imageUrl(), s.categoryId(), s.commissionRateBps(), s.returnWindowDays(), true,
                category + "/phones"));
        String code = "DASHAIN" + suffix();
        Map<String, Object> sale = couponBody(code, "PERCENT", "500", null);
        sale.put("everyItem", true);
        sale.put("categoryPaths", List.of(category));
        UUID saleId = uuid(body(call(post("/api/v1/admin/coupons"), adminToken, sale).andExpect(status().isCreated())).get("data").get("id"));
        try {
            UUID customer = UUID.randomUUID();
            String token = OrderTestSupport.userToken(customer, Role.CUSTOMER);
            call(post("/api/v1/cart/items"), token, Map.of("variantId", phone, "quantity", 2));
            call(post("/api/v1/cart/items"), token, Map.of("variantId", novel, "quantity", 1));
            // 5% of 1,999 is 99 whole rupees a unit; the novel is in another category and keeps its price.
            JsonNode preview = body(call(post("/api/v1/checkout/preview"), token, Map.of())
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.discount").value(198.00))
                    .andExpect(jsonPath("$.data.couponAutomatic").value(true)));
            assertThat(shares(preview)).containsExactlyInAnyOrder("198.00", "0.00");
            // Typing the sale's own name adds nothing on top.
            call(post("/api/v1/checkout/preview"), token, Map.of("couponCode", code))
                    .andExpect(jsonPath("$.data.discount").value(198.00));
            // A category that does not cover anything in the cart gives nothing.
            sale.put("categoryPaths", List.of(category + "-other"));
            call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/admin/coupons/" + saleId), adminToken, sale)
                    .andExpect(status().isOk());
            call(post("/api/v1/checkout/preview"), token, Map.of()).andExpect(jsonPath("$.data.discount").value(0.00));
        } finally {
            sale.put("active", false);
            call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/admin/coupons/" + saleId), adminToken, sale);
        }
    }

    @Test
    void couponRulesAreEnforcedAndOnlyAdminsManageThem() throws Exception {
        String code = "TEN" + suffix();
        call(post("/api/v1/admin/coupons"), moderatorToken, couponBody(code, "FIXED", "1000", null)).andExpect(status().isForbidden());
        coupon(code, "FIXED", "1000", "5000");
        call(post("/api/v1/admin/coupons"), adminToken, couponBody(code.toLowerCase(), "FIXED", "1000", "5000"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COUPON_CODE_TAKEN"));

        String token = OrderTestSupport.userToken(UUID.randomUUID(), Role.CUSTOMER);
        call(post("/api/v1/cart/items"), token, Map.of("variantId", novel, "quantity", 1));
        call(post("/api/v1/checkout/preview"), token, Map.of("couponCode", code))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("COUPON_MINIMUM_NOT_MET"));
        call(post("/api/v1/checkout/preview"), token, Map.of("couponCode", "NOPE" + suffix()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("COUPON_NOT_FOUND"));
        call(post("/api/v1/checkout/preview"), token, Map.of("couponCode", "<script>"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theMarketplacesPlanDecidesPaymentMethodsCouponsAndMonthlyOrders() throws Exception {
        String token = OrderTestSupport.userToken(UUID.randomUUID(), Role.CUSTOMER);
        UUID address = address(token);
        call(post("/api/v1/cart/items"), token, Map.of("variantId", novel, "quantity", 1)).andExpect(status().isOk());

        // A payment method the plan does not include is refused, with the cart untouched.
        testTenant.without(Feature.PAYMENT_ESEWA, Feature.COUPONS);
        call(post("/api/v1/orders"), token, place(UUID.randomUUID(), address, null, "ESEWA", "2500.00"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FEATURE_NOT_IN_PLAN"));
        call(post("/api/v1/checkout/preview"), token, Map.of("couponCode", "ANY" + suffix()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FEATURE_NOT_IN_PLAN"));
        call(get("/api/v1/admin/coupons"), adminToken, null)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FEATURE_NOT_IN_PLAN"));
        call(get("/api/v1/cart"), token, null).andExpect(jsonPath("$.data.stores[0].lines[0].quantity").value(1));

        // The monthly order allowance is used up: nothing is reserved or created.
        testTenant.reset();
        testTenant.limit(Quota.ORDERS_PER_MONTH, quotas.used(Quota.ORDERS_PER_MONTH));
        call(post("/api/v1/orders"), token, place(UUID.randomUUID(), address, null, "ESEWA", "2500.00"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));
        testTenant.limit(Quota.ORDERS_PER_MONTH, quotas.used(Quota.ORDERS_PER_MONTH) + 1);
        call(post("/api/v1/orders"), token, place(UUID.randomUUID(), address, null, "ESEWA", "2500.00")).andExpect(status().isCreated());

        // The daily allowance: refused at the limit with a message for the shopper, and the admin sees what is left.
        call(post("/api/v1/cart/items"), token, Map.of("variantId", novel, "quantity", 1)).andExpect(status().isOk());
        testTenant.limit(Quota.ORDERS_PER_MONTH, null).limit(Quota.ORDERS_PER_DAY, quotas.used(Quota.ORDERS_PER_DAY));
        call(post("/api/v1/orders"), token, place(UUID.randomUUID(), address, null, "ESEWA", "2500.00"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"))
                .andExpect(jsonPath("$.message").value(Quota.ORDERS_PER_DAY.exceeded()));
        long used = quotas.used(Quota.ORDERS_PER_DAY);
        testTenant.limit(Quota.ORDERS_PER_DAY, used + 1);
        call(get("/api/v1/admin/orders/daily-limit"), adminToken, null).andExpect(jsonPath("$.data.remaining").value(1));
        int notices = jdbc.sql("select count(*) from outbox_events where event_type = 'order.daily-limit'").query(Integer.class).single();
        call(post("/api/v1/orders"), token, place(UUID.randomUUID(), address, null, "ESEWA", "2500.00")).andExpect(status().isCreated());
        call(get("/api/v1/admin/orders/daily-limit"), adminToken, null)
                .andExpect(jsonPath("$.data.used").value((int) used + 1)).andExpect(jsonPath("$.data.remaining").value(0));
        // Using the last one tells the administrators.
        org.assertj.core.api.Assertions.assertThat(jdbc.sql("select count(*) from outbox_events where event_type = 'order.daily-limit'").query(Integer.class).single()).isEqualTo(notices + 1);
        testTenant.reset();
    }

    @Autowired
    com.multivendor.marketplace.shared.test.TestTenant testTenant;
    @Autowired
    com.multivendor.marketplace.shared.persistence.tenant.QuotaCounter quotas;

    // ---- helpers ------------------------------------------------------------------------------------------

    String lastCoupon;

    @Test
    void aClosingAccountWaitsForOpenOrdersThenItsAddressesAndCartAreForgotten() throws Exception {
        UUID customer = UUID.randomUUID();
        String token = OrderTestSupport.userToken(customer, Role.CUSTOMER);
        String auth = OrderTestSupport.serviceToken("auth-service", "internal orders.read");
        UUID home = address(token);
        UUID office = address(token);
        fillCart(token);
        call(post("/api/v1/orders"), token, place(UUID.randomUUID(), home, null, "CASH_ON_DELIVERY", "9500.00")).andExpect(status().isCreated());
        call(get("/internal/v1/customers/" + customer + "/standing"), auth, null).andExpect(jsonPath("$.data.openOrders").value(1));
        call(get("/internal/v1/customers/" + customer + "/standing"), token, null).andExpect(status().isForbidden());

        // Download my data: saved addresses, orders with items.
        call(get("/api/v1/orders/my-data"), token, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.addresses", hasSize(2))).andExpect(jsonPath("$.data.orders", hasSize(1)))
                .andExpect(jsonPath("$.data.orderItems", hasSize(3)));

        // Removing an address hides it but keeps the row; the other becomes the default.
        call(delete("/api/v1/addresses/" + home), token, null).andExpect(status().isOk());
        call(get("/api/v1/addresses"), token, null).andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].id").value(office.toString())).andExpect(jsonPath("$.data[0].isDefault").value(true));
        assertThat(jdbc.sql("select deleted_at is not null from addresses where id = :id").param("id", home).query(Boolean.class).single()).isTrue();
        call(post("/api/v1/orders"), token, place(UUID.randomUUID(), home, null, "CASH_ON_DELIVERY", "0.00"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ADDRESS_NOT_FOUND"));

        // The account is closed: addresses and cart go, the order stays.
        fillCart(token);
        String event = """
                {"id":"%s","type":"auth.account-deleted","aggregateId":"%s","source":"auth-service","occurredAt":"%s",
                 "payload":{"userId":"%s","deletedAt":"%s"},"tenant":"%s"}""".formatted(UUID.randomUUID(), customer, Instant.now(),
                customer, Instant.now(), com.multivendor.marketplace.shared.test.TestTenant.KEY);
        mvc.perform(post("/internal/v1/events").header("Authorization", "Bearer " + OrderTestSupport.serviceToken("auth-service", "internal events.deliver"))
                .contentType(MediaType.APPLICATION_JSON).content(event)).andExpect(status().is2xxSuccessful());
        assertThat(jdbc.sql("select count(*) from addresses where customer_id = :c and deleted_at is null").param("c", customer).query(Long.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from cart_items where customer_id = :c").param("c", customer).query(Long.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from customer_orders where customer_id = :c").param("c", customer).query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void automaticOffersApplyWithoutACodeAndFirstOrderCouponsOnlyOnce() throws Exception {
        String tag = suffix();
        Map<String, Object> flat = couponBody("FLAT" + tag, "FIXED", "300", "5000");
        flat.putAll(Map.of("automatic", true, "description", "Rs 300 off over Rs 5,000 " + tag));
        Map<String, Object> welcome = couponBody("HELLO" + tag, "PERCENT", "1000", null);
        welcome.putAll(Map.of("automatic", true, "firstOrderOnly", true, "maxDiscount", "700", "description", "10% off your first order " + tag));
        Map<String, Object> typed = couponBody("FIRST" + tag, "FIXED", "500", null);
        typed.put("firstOrderOnly", true);
        List<Map<String, Object>> autos = List.of(flat, welcome);
        List<UUID> ids = new ArrayList<>();
        try {
            for (Map<String, Object> c : List.of(flat, welcome, typed)) {
                ids.add(uuid(body(call(post("/api/v1/admin/coupons"), adminToken, c).andExpect(status().isCreated())
                        .andExpect(jsonPath("$.data.automatic").value(c.getOrDefault("automatic", false)))).get("data").get("id")));
            }
            // The storefront sees the automatic offers, without codes; the typed coupon stays private.
            String offers = mvc.perform(get("/api/v1/offers")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(offers).contains("10% off your first order " + tag, "Rs 300 off over Rs 5,000 " + tag).doesNotContain("FIRST" + tag, "FLAT" + tag, "HELLO" + tag);

            String token = OrderTestSupport.userToken(UUID.randomUUID(), Role.CUSTOMER);
            fillCart(token);
            UUID address = address(token);
            // No code: of the two that fit 9,000 of goods, the larger (10% capped at 700) is applied by itself.
            call(post("/api/v1/checkout/preview"), token, Map.of()).andExpect(jsonPath("$.data.discount").value(700.00))
                    .andExpect(jsonPath("$.data.couponCode").value("HELLO" + tag)).andExpect(jsonPath("$.data.couponAutomatic").value(true));
            // A typed code replaces it: one discount per order.
            call(post("/api/v1/checkout/preview"), token, Map.of("couponCode", "FIRST" + tag)).andExpect(jsonPath("$.data.discount").value(500.00))
                    .andExpect(jsonPath("$.data.couponAutomatic").value(false));
            call(post("/api/v1/orders"), token, place(UUID.randomUUID(), address, null, "CASH_ON_DELIVERY", "8800.00"))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.data.discountTotal").value(700.00));

            // The second order: no longer a first order, so only the Rs 300 offer applies, and the first-order code is refused.
            fillCart(token);
            call(post("/api/v1/checkout/preview"), token, Map.of()).andExpect(jsonPath("$.data.discount").value(300.00))
                    .andExpect(jsonPath("$.data.couponCode").value("FLAT" + tag));
            call(post("/api/v1/checkout/preview"), token, Map.of("couponCode", "FIRST" + tag))
                    .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("COUPON_FIRST_ORDER_ONLY"));
        } finally {
            // Switch the automatic offers off so other tests' totals are not discounted.
            for (int i = 0; i < Math.min(ids.size(), autos.size()); i++) {
                Map<String, Object> off = new HashMap<>(autos.get(i));
                off.put("active", false);
                call(put("/api/v1/admin/coupons/" + ids.get(i)), adminToken, off).andExpect(status().isOk());
            }
        }
    }

    private void coupon(String code, String type, String value, String minimum) throws Exception {
        call(post("/api/v1/admin/coupons"), adminToken, couponBody(code, type, value, minimum)).andExpect(status().isCreated());
        lastCoupon = code;
    }

    private Map<String, Object> couponBody(String code, String type, String value, String minimum) {
        Map<String, Object> body = new HashMap<>(Map.of("code", code, "discountType", type, "discountValue", value,
                "startsAt", Instant.now().minusSeconds(60).toString(), "endsAt", Instant.now().plusSeconds(86400).toString(),
                "perCustomerLimit", 1, "active", true));
        if (minimum != null) {
            body.put("minOrderValue", minimum);
        }
        return body;
    }

    @Test
    void reportsShowSalesStoresAndAStoreBuyingFromItself() throws Exception {
        org.mockito.Mockito.doThrow(new com.multivendor.marketplace.shared.kernel.error.BusinessException(
                        com.multivendor.marketplace.shared.kernel.vendor.VendorAccessErrorCode.CONFLICT_OF_INTEREST))
                .when(access).requireNotMember(handicrafts);
        UUID address = address(vendorToken);
        fillCart(vendorToken);
        call(post("/api/v1/orders"), vendorToken, place(UUID.randomUUID(), address, null, "CASH_ON_DELIVERY", "9500.00"))
                .andExpect(status().isCreated());
        Instant from = Instant.now().minusSeconds(3600);
        Instant to = Instant.now().plusSeconds(3600);

        call(get("/api/v1/admin/orders/reports/overview"), moderatorToken, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.awaitingStore").value(org.hamcrest.Matchers.greaterThanOrEqualTo(3)));
        JsonNode byStore = body(call(get("/api/v1/admin/orders/reports/sales").param("from", from.toString()).param("to", to.toString())
                .param("by", "STORE"), adminToken, null).andExpect(status().isOk()));
        assertThat(byStore.get("data").findValuesAsString("key")).contains(handicrafts.toString(), tea.toString(), books.toString());
        call(get("/api/v1/admin/orders/reports/sales").param("from", from.toString()).param("to", to.toString()).param("by", "CATEGORY"),
                adminToken, null).andExpect(status().isOk()).andExpect(jsonPath("$.data[0].units").isNumber());
        JsonNode risks = body(call(get("/api/v1/admin/orders/reports/risks").param("from", from.toString()).param("to", to.toString()),
                adminToken, null));
        assertThat(risks.get("data")).anyMatch(r -> r.get("kind").asString().equals("SELF_PURCHASE")
                && r.get("subject").asString().equals(handicrafts.toString()));
        call(get("/api/v1/admin/orders/reports/stores").param("from", from.toString()).param("to", to.toString()), adminToken, null)
                .andExpect(jsonPath("$.data[?(@.vendorId == '" + handicrafts + "')].selfPurchases").value(org.hamcrest.Matchers.hasItem(
                        org.hamcrest.Matchers.greaterThanOrEqualTo(1))));
        call(get("/api/v1/admin/orders/reports/ageing"), adminToken, null).andExpect(status().isOk());
        call(get("/api/v1/admin/orders/reports/sales").param("from", to.toString()).param("to", from.toString()), adminToken, null)
                .andExpect(jsonPath("$.code").value("INVALID_DATE_RANGE"));
        call(get("/api/v1/admin/orders/reports/overview"), sitaToken, null).andExpect(status().isForbidden());
    }

    private void fillCart(String token) throws Exception {
        for (UUID variant : List.of(bowl, teaBox, novel)) {
            call(post("/api/v1/cart/items"), token, Map.of("variantId", variant, "quantity", 1)).andExpect(status().isOk());
        }
    }

    private UUID address(String token) throws Exception {
        return uuid(body(call(post("/api/v1/addresses"), token, Map.of("recipientName", "Sita Sharma", "phone", "+9779812345678",
                "province", "Bagmati", "district", "Kathmandu", "city", "Kathmandu", "area", "Baneshwor-10", "makeDefault", true))
                .andExpect(status().isCreated())).get("data").get("id"));
    }

    private Map<String, Object> place(UUID checkout, UUID address, String coupon, String method, String total) {
        Map<String, Object> body = new HashMap<>(Map.of("checkoutId", checkout, "addressId", address, "paymentMethod", method,
                "expectedTotal", total));
        if (coupon != null) {
            body.put("couponCode", coupon);
        }
        return body;
    }

    private UUID product(UUID vendor, String vendorName, String title, String price, int available) {
        UUID variant = UUID.randomUUID();
        products.put(variant, new VariantSnapshot(variant, UUID.randomUUID(), vendor, vendorName, "SKU-" + suffix(), title, "Standard",
                new BigDecimal(price), "https://img.example/" + variant + ".jpg", UUID.randomUUID(), 1000, 7, true, "home/kitchen"));
        stock.put(variant, available);
        return variant;
    }

    private List<String> shares(JsonNode preview) {
        List<String> out = new ArrayList<>();
        preview.get("data").get("stores").forEach(s -> s.get("lines").forEach(l -> out.add(l.get("discountShare").decimalValue().setScale(2).toPlainString())));
        return out;
    }

    private UUID partOf(JsonNode parts, UUID vendor) {
        for (JsonNode p : parts) {
            if (p.get("vendorId").asString().equals(vendor.toString())) {
                return uuid(p.get("id"));
            }
        }
        throw new AssertionError("no part for " + vendor);
    }

    private long stockReleased(String reference) {
        return jdbc.sql("select count(*) from outbox_events where event_type = 'order.stock-released' and payload ->> 'reference' = :ref")
                .param("ref", reference).query(Long.class).single();
    }

    private long events(String type, UUID orderId) {
        return jdbc.sql("select count(*) from outbox_events where event_type = :type and aggregate_id = :id")
                .param("type", type).param("id", orderId.toString()).query(Long.class).single();
    }

    private static String sale(UUID vendor, UUID part) {
        return "/api/v1/sales/vendors/" + vendor + "/orders/" + part;
    }

    @Test
    void eachMarketplaceHasItsOwnOrderRulesAndItsDeadlinesRunAsJobs() throws Exception {
        // The super-admin gave this marketplace a Rs 150 delivery charge and two hours to pay.
        testTenant.setting(com.multivendor.marketplace.shared.kernel.tenant.Setting.ORDER_DELIVERY_CHARGE, "150")
                .setting(com.multivendor.marketplace.shared.kernel.tenant.Setting.ORDER_PAYMENT_WINDOW, "PT2H");
        UUID address = address(ramToken);
        call(post("/api/v1/cart/items"), ramToken, Map.of("variantId", novel, "quantity", 1)).andExpect(status().isOk());
        JsonNode order = body(call(post("/api/v1/orders"), ramToken, place(UUID.randomUUID(), address, null, "KHALTI", "2150.00"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.deliveryCharge").value(150.00)));
        UUID orderId = uuid(order.get("data").get("id"));
        java.time.Instant due = java.time.Instant.parse(order.get("data").get("paymentDueAt").asString());
        assertThat(java.time.Duration.between(java.time.Instant.now(), due)).isBetween(java.time.Duration.ofMinutes(115), java.time.Duration.ofMinutes(121));
        // A later change does not move a deadline already given.
        testTenant.setting(com.multivendor.marketplace.shared.kernel.tenant.Setting.ORDER_PAYMENT_WINDOW, "PT15M");
        call(get("/api/v1/orders/" + orderId), ramToken, null).andExpect(jsonPath("$.data.paymentDueAt").value(order.get("data").get("paymentDueAt").asString()));
        jdbc.sql("update customer_orders set payment_due_at = now() - interval '1 minute' where id = :id").param("id", orderId).update();

        String scheduler = OrderTestSupport.serviceToken("scheduler-service", "internal jobs.run");
        String job = "/internal/v1/jobs/order.payment-deadlines";
        Map<String, Object> run = Map.of("runId", UUID.randomUUID(), "trigger", "SCHEDULED", "maxSeconds", 30, "maxItems", 100);
        call(get("/internal/v1/jobs"), scheduler, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].key").value(org.hamcrest.Matchers.hasItems("order.payment-deadlines", "order.acceptance-deadlines")));
        // Only scheduler-service (scope jobs.run) may start jobs.
        call(post(job + "/runs"), ramToken, run).andExpect(status().isForbidden());
        call(post(job + "/runs"), OrderTestSupport.serviceToken("payment-service", "internal"), run).andExpect(status().isForbidden());

        // Paused by the super-admin: skipped, not failed, and the order is untouched.
        call(put(job + "/pause"), scheduler, Map.of("paused", true, "reason", "Payment provider outage"))
                .andExpect(status().isOk());
        call(post(job + "/runs"), scheduler, run).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outcome").value("SKIPPED")).andExpect(jsonPath("$.data.note").value("Paused: Payment provider outage"));
        call(get("/api/v1/orders/" + orderId), ramToken, null).andExpect(jsonPath("$.data.status").value("PLACED"));

        // Another run still holds the lease (another instance, or a run that has not finished): skipped.
        call(put(job + "/pause"), scheduler, Map.of("paused", false));
        jdbc.sql("update job_state set locked_until = now() + interval '1 minute', run_id = :r where job_key = 'order.payment-deadlines'")
                .param("r", UUID.randomUUID()).update();
        call(post(job + "/runs"), scheduler, run).andExpect(jsonPath("$.data.outcome").value("SKIPPED"))
                .andExpect(jsonPath("$.data.note").value("Already running."));
        // A crashed run's lease simply expires.
        jdbc.sql("update job_state set locked_until = now() - interval '1 second' where job_key = 'order.payment-deadlines'").update();
        call(post(job + "/runs"), scheduler, Map.of("runId", UUID.randomUUID(), "trigger", "SCHEDULED", "maxSeconds", 30, "maxItems", 100,
                "nextExpectedAt", java.time.Instant.now().plusSeconds(60).toString()))
                .andExpect(jsonPath("$.data.outcome").value("SUCCEEDED")).andExpect(jsonPath("$.data.processed").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));
        call(get("/api/v1/orders/" + orderId), ramToken, null).andExpect(jsonPath("$.data.status").value("CANCELLED"));
        Map<String, Object> state = jdbc.sql("select last_outcome, last_trigger, locked_until, next_expected_at from job_state where job_key = 'order.payment-deadlines'")
                .query().singleRow();
        assertThat(state.get("last_outcome")).isEqualTo("SUCCEEDED");
        assertThat(state.get("locked_until")).isNull();
        assertThat(state.get("next_expected_at")).isNotNull();

        // Unknown jobs are skipped, not errors (an old scheduler talking to a newer service, or the reverse).
        call(post("/internal/v1/jobs/order.no-such-job/runs"), scheduler, run).andExpect(jsonPath("$.data.outcome").value("SKIPPED"));
        // Deadlines still run while the marketplace is suspended (stock goes back); not once it is terminated.
        testTenant.status(com.multivendor.marketplace.shared.test.TestTenant.ID, com.multivendor.marketplace.shared.kernel.tenant.TenantStatus.TERMINATED);
        assertThat(jobs.execute("order.payment-deadlines", new com.multivendor.marketplace.shared.persistence.job.JobRun(UUID.randomUUID(),
                com.multivendor.marketplace.shared.persistence.job.JobRun.Trigger.MANUAL, java.time.Instant.now().plusSeconds(10), 10), null).outcome())
                .isEqualTo(com.multivendor.marketplace.shared.persistence.job.JobResult.Outcome.SKIPPED);
        testTenant.status(com.multivendor.marketplace.shared.test.TestTenant.ID, com.multivendor.marketplace.shared.kernel.tenant.TenantStatus.SUSPENDED);
        assertThat(jobs.execute("order.payment-deadlines", new com.multivendor.marketplace.shared.persistence.job.JobRun(UUID.randomUUID(),
                com.multivendor.marketplace.shared.persistence.job.JobRun.Trigger.MANUAL, java.time.Instant.now().plusSeconds(10), 10), null).outcome())
                .isEqualTo(com.multivendor.marketplace.shared.persistence.job.JobResult.Outcome.SUCCEEDED);
        testTenant.reset();
    }

    @Autowired
    com.multivendor.marketplace.shared.persistence.job.JobExecutor jobs;

    private ResultActions call(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        request.header("Authorization", "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static UUID uuid(JsonNode node) {
        return UUID.fromString(node.asString());
    }

    private static String suffix() {
        return UUID.randomUUID().toString().substring(0, 6).toUpperCase();
    }
}
