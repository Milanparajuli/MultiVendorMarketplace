package com.multivendor.marketplace.inventory;

import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import com.multivendor.marketplace.inventory.reservation.ReservationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Guide chapter 5: the three numbers, the last unit, movement history, returns. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(InventoryTestSupport.class)
class InventoryFlowIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JsonMapper json;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    ReservationService reservations;
    @MockitoBean
    VendorAccess access;

    final UUID vendor = UUID.randomUUID();
    final UUID owner = UUID.randomUUID();
    String ownerToken;
    final String orders = InventoryTestSupport.serviceToken("order-service", "internal inventory.reserve inventory.read");

    @BeforeEach
    void setUp() {
        ownerToken = InventoryTestSupport.userToken(owner, Role.CUSTOMER, Role.VENDOR_OWNER);
        given(access.require(any(), any())).willAnswer(inv -> CurrentUser.require().id());
    }

    @Test
    void aNewMarketplaceIsSetUpWhenTenantServiceAnnouncesIt() throws Exception {
        com.multivendor.marketplace.shared.test.TenantProvisioningCheck.newMarketplaceIsSetUp(mvc, jdbc,
                InventoryTestSupport.serviceToken("tenant-service", "internal events.deliver"), "stock_items");
    }

    @Test
    void earbudsFollowTheGuideTable() throws Exception {
        UUID earbuds = newVariant("TN-EARBUDS");
        move(earbuds, "RESTOCK", 50, null).andExpect(jsonPath("$.data.available").value(50));

        // Sita's order confirmed: 50 / 1 / 49.
        reserve("SO-1001", null, earbuds, 1).andExpect(status().isCreated());
        levels(earbuds, 50, 1, 49);
        // Dispatched: 49 / 0 / 49.
        internal(post("/internal/v1/reservations/SO-1001/dispatch"), Map.of("variantIds", List.of(earbuds))).andExpect(status().isOk());
        levels(earbuds, 49, 0, 49);
        // Another customer orders 2, then cancels before dispatch: 49 / 2 / 47, then 49 / 0 / 49.
        reserve("SO-1002", Instant.now().plusSeconds(86_400), earbuds, 2);
        levels(earbuds, 49, 2, 47);
        internal(post("/internal/v1/reservations/SO-1002/release"), Map.of("reason", "Customer cancelled"))
                .andExpect(jsonPath("$.data.status").value("CLOSED"))
                .andExpect(jsonPath("$.data.lines[0].status").value("RELEASED"));
        levels(earbuds, 49, 0, 49);

        // Retrying a reservation is harmless; reusing its reference for something else is refused.
        reserve("SO-1003", null, earbuds, 3).andExpect(status().isCreated());
        reserve("SO-1003", null, earbuds, 3).andExpect(status().isCreated());
        levels(earbuds, 49, 3, 46);
        reserve("SO-1003", null, earbuds, 4).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESERVATION_REFERENCE_CONFLICT"));

        // Every change is in the history, newest first, with its cause.
        JsonNode history = body(call(get(items() + "/" + earbuds + "/movements"), ownerToken, null)).get("data").get("content");
        List<String> types = new ArrayList<>();
        history.forEach(m -> types.add(m.get("movementType").asString()));
        assertThat(types).containsExactly("RESERVE", "RELEASE", "RESERVE", "DISPATCH", "RESERVE", "RESTOCK");

        // History cannot be rewritten.
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.sql("delete from stock_movements").update())
                .hasMessageContaining("append-only");
    }

    @Test
    void onlyOneCustomerGetsTheLastUnit() throws Exception {
        UUID largeBowl = newVariant("HC-BOWL-L");
        move(largeBowl, "RESTOCK", 1, null);
        int buyers = 8;
        ExecutorService pool = Executors.newFixedThreadPool(buyers);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < buyers; i++) {
            String reference = "SO-RACE-" + i + "-" + largeBowl.toString().substring(0, 8);
            Callable<Integer> buy = () -> {
                start.await();
                return reserve(reference, null, largeBowl, 1).andReturn().getResponse().getStatus();
            };
            results.add(pool.submit(buy));
        }
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : results) {
            statuses.add(f.get());
        }
        pool.shutdown();
        assertThat(statuses).containsOnlyOnce(201);
        assertThat(statuses.stream().filter(s -> s == 409).count()).isEqualTo(buyers - 1);
        levels(largeBowl, 1, 1, 0);

        // The losers are told which line failed and why.
        reserve("SO-LATE-" + largeBowl.toString().substring(0, 8), null, largeBowl, 1)
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_STOCK"))
                .andExpect(jsonPath("$.errors[0].field").value("lines[0].quantity"))
                .andExpect(jsonPath("$.errors[0].message").value("only 0 available"));

        // Going out of stock was announced to the catalogue.
        assertThat(jdbc.sql("""
                        select count(*) from outbox_events e join outbox_deliveries d on d.event_id = e.id
                        where e.event_type = 'inventory.availability-changed' and d.subscriber = 'catalog-service'
                          and e.aggregate_id = :id and (e.payload ->> 'inStock')::boolean = false
                        """).param("id", largeBowl.toString()).query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void unpaidHoldsExpireAndReturnToSale() throws Exception {
        UUID scarf = newVariant("EW-SCARF");
        move(scarf, "RESTOCK", 2, null);
        String reference = "SO-EXP-" + scarf.toString().substring(0, 8);
        reserve(reference, Instant.now().plusSeconds(2), scarf, 2);
        levels(scarf, 2, 2, 0);
        jdbc.sql("update reservations set expires_at = now() - interval '1 minute' where reference = :r").param("r", reference).update();
        reservations.expireBatch();
        levels(scarf, 2, 0, 2);
        internal(get("/internal/v1/reservations/" + reference), null)
                .andExpect(jsonPath("$.data.status").value("CLOSED"))
                .andExpect(jsonPath("$.data.lines[0].status").value("EXPIRED"));
        assertThat(jdbc.sql("select count(*) from outbox_events where event_type = 'inventory.reservation-expired' and payload ->> 'reference' = :r")
                .param("r", reference).query(Long.class).single()).isEqualTo(1);

        // A confirmed (paid) hold never expires.
        String paid = "SO-PAID-" + scarf.toString().substring(0, 8);
        reserve(paid, Instant.now().plusSeconds(3600), scarf, 1);
        internal(post("/internal/v1/reservations/" + paid + "/confirm"), null).andExpect(jsonPath("$.data.expiresAt").isEmpty());
        // Extending a confirmed hold changes nothing: it already never expires.
        internal(post("/internal/v1/reservations/" + paid + "/extend"), Map.of("until", Instant.now().plusSeconds(7200).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.expiresAt").isEmpty());
    }

    @Test
    void aHoldCanBeExtendedWhileAPaymentIsVerifiedButNeverShortenedOrRevived() throws Exception {
        UUID lamp = newVariant("EW-LAMP");
        move(lamp, "RESTOCK", 1, null);
        String reference = "SO-EXT-" + lamp.toString().substring(0, 8);
        Instant first = Instant.now().plusSeconds(600);
        reserve(reference, first, lamp, 1);
        Instant later = Instant.now().plus(java.time.Duration.ofHours(48));
        internal(post("/internal/v1/reservations/" + reference + "/extend"), Map.of("until", later.toString())).andExpect(status().isOk());
        assertThat(expiresAt(reference)).isCloseTo(later, org.assertj.core.api.Assertions.within(1, java.time.temporal.ChronoUnit.SECONDS));
        // Earlier than now set: unchanged. Repeating: unchanged.
        internal(post("/internal/v1/reservations/" + reference + "/extend"), Map.of("until", first.toString())).andExpect(status().isOk());
        internal(post("/internal/v1/reservations/" + reference + "/extend"), Map.of("until", later.toString())).andExpect(status().isOk());
        assertThat(expiresAt(reference)).isCloseTo(later, org.assertj.core.api.Assertions.within(1, java.time.temporal.ChronoUnit.SECONDS));
        internal(post("/internal/v1/reservations/" + reference + "/extend"), Map.of("until", Instant.now().plus(java.time.Duration.ofDays(31)).toString()))
                .andExpect(status().isBadRequest());
        // Ended (or past its time, not yet swept): refused, the stock may be sold already.
        jdbc.sql("update reservations set expires_at = now() - interval '1 second' where reference = :r").param("r", reference).update();
        internal(post("/internal/v1/reservations/" + reference + "/extend"), Map.of("until", later.toString()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RESERVATION_EXPIRED"));
        reservations.expireBatch();
        internal(post("/internal/v1/reservations/" + reference + "/extend"), Map.of("until", later.toString()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RESERVATION_EXPIRED"));
        internal(post("/internal/v1/reservations/SO-NOPE-1/extend"), Map.of("until", later.toString())).andExpect(status().isNotFound());
    }

    @Test
    void fiscalYearOrderNumbersWorkAsReferences() throws Exception {
        UUID kettle = newVariant("EW-KETTLE");
        move(kettle, "RESTOCK", 2, null);
        String number = "2083/84-" + String.format("%06d", (int) (Math.random() * 999_999));
        reserve(number, Instant.now().plusSeconds(600), kettle, 1).andExpect(status().isCreated());
        Instant later = Instant.now().plus(java.time.Duration.ofHours(48));
        internal(post("/internal/v1/reservations/extend"), Map.of("reference", number, "until", later.toString())).andExpect(status().isOk());
        assertThat(expiresAt(number)).isCloseTo(later, org.assertj.core.api.Assertions.within(1, java.time.temporal.ChronoUnit.SECONDS));
        orderEvent("order.payment-completed", Map.of("reference", number)).andExpect(status().isOk());
        levels(kettle, 2, 1, 1);
        internal(post("/internal/v1/reservations/extend"), Map.of("reference", "../x", "until", later.toString()))
                .andExpect(status().isBadRequest());
    }

    private Instant expiresAt(String reference) {
        return jdbc.sql("select expires_at from reservations where reference = :r").param("r", reference)
                .query(java.sql.Timestamp.class).single().toInstant();
    }

    @Test
    void orderEventsSettleOnlyWhatIsStillHeld() throws Exception {
        UUID bowl = newVariant("OE-BOWL");
        UUID tea = newVariant("OE-TEA");
        move(bowl, "RESTOCK", 5, null);
        move(tea, "RESTOCK", 5, null);
        String reference = "HB-OE-" + bowl.toString().substring(0, 8);
        internal(post("/internal/v1/reservations"), Map.of("reference", reference, "expiresAt", Instant.now().plusSeconds(3600).toString(),
                "lines", List.of(Map.of("variantId", bowl, "quantity", 2), Map.of("variantId", tea, "quantity", 1)))).andExpect(status().isCreated());

        // Paid: the hold stops expiring. Sent twice, nothing changes the second time.
        orderEvent("order.payment-completed", Map.of("reference", reference, "variantIds", List.of())).andExpect(status().isOk());
        orderEvent("order.payment-completed", Map.of("reference", reference, "variantIds", List.of())).andExpect(status().isOk());
        internal(get("/internal/v1/reservations/" + reference), null).andExpect(jsonPath("$.data.expiresAt").isEmpty());

        // The tea store rejects: its line goes back on sale; the bowl ships.
        orderEvent("order.stock-released", Map.of("reference", reference, "variantIds", List.of(tea), "reason", "Vendor rejected"));
        orderEvent("order.vendor-order-dispatched", Map.of("reference", reference, "variantIds", List.of(bowl)));
        levels(tea, 5, 0, 5);
        levels(bowl, 3, 0, 3);

        // A late "release everything" (e.g. the customer's cancel raced the dispatch) cannot un-ship the bowl.
        orderEvent("order.stock-released", Map.of("reference", reference, "variantIds", List.of(), "reason", "Order cancelled"))
                .andExpect(status().isOk());
        levels(bowl, 3, 0, 3);

        // A release for a checkout whose hold was never made (checkout abandoned before inventory answered) is a no-op.
        orderEvent("order.stock-released", Map.of("reference", "HB-NEVER-" + bowl, "variantIds", List.of(), "reason", "Checkout abandoned"))
                .andExpect(status().isOk());

        // Only order-service may send order events.
        String forged = json.writeValueAsString(Map.of("id", UUID.randomUUID(), "type", "order.stock-released", "aggregateId", reference,
                "source", "order-service", "occurredAt", Instant.now().toString(), "payload", Map.of("reference", reference)));
        mvc.perform(post("/internal/v1/events").contentType(MediaType.APPLICATION_JSON).content(forged)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + InventoryTestSupport.serviceToken("catalog-service", "internal events.deliver")))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void storesKeepStockInSeveralWarehousesThatAlwaysAddUpToWhatCanBeSold() throws Exception {
        String base = "/api/v1/inventory/vendors/" + vendor + "/warehouses";
        UUID mug = newVariant("WH-MUG");
        // Every store has a main warehouse; a restock without a warehouse lands there.
        move(mug, "RESTOCK", 10, null);
        UUID main = uuid(body(call(get(base), ownerToken, null).andExpect(jsonPath("$.data", org.hamcrest.Matchers.hasSize(1)))
                .andExpect(jsonPath("$.data[0].main").value(true)).andExpect(jsonPath("$.data[0].units").value(10))).get("data").get(0).get("id"));

        UUID pokhara = uuid(body(call(post(base), ownerToken, Map.of("name", "Pokhara shop", "code", "pkr-1", "city", "Pokhara"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.code").value("PKR-1"))).get("data").get("id"));
        call(post(base), ownerToken, Map.of("name", "Again", "code", "PKR-1")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("WAREHOUSE_CODE_TAKEN"));

        // Restock into Pokhara, move 3 from main to Pokhara, count Pokhara: the totals follow.
        call(post(items() + "/" + mug + "/movements"), ownerToken, Map.of("type", "RESTOCK", "quantity", 4, "warehouseId", pokhara))
                .andExpect(jsonPath("$.data.physical").value(14));
        call(post(items() + "/" + mug + "/transfers"), ownerToken, Map.of("fromWarehouseId", main, "toWarehouseId", pokhara, "quantity", 3))
                .andExpect(jsonPath("$.data.physical").value(14));
        call(post(items() + "/" + mug + "/transfers"), ownerToken, Map.of("fromWarehouseId", main, "toWarehouseId", pokhara, "quantity", 99))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("WAREHOUSE_STOCK_SHORT"));
        call(post(items() + "/" + mug + "/transfers"), ownerToken, Map.of("fromWarehouseId", main, "toWarehouseId", main, "quantity", 1))
                .andExpect(jsonPath("$.code").value("SAME_WAREHOUSE"));
        call(post(items() + "/" + mug + "/movements"), ownerToken, Map.of("type", "COUNT", "quantity", 6, "reason", "Shelf count", "warehouseId", pokhara))
                .andExpect(jsonPath("$.data.physical").value(13));
        call(get(items() + "/" + mug + "/warehouses"), ownerToken, null)
                .andExpect(jsonPath("$.data[0].warehouseId").value(main.toString())).andExpect(jsonPath("$.data[0].physical").value(7))
                .andExpect(jsonPath("$.data[1].physical").value(6));

        // An order of 9 is dispatched: 7 from the main warehouse, then 2 from Pokhara.
        String reference = "HB-WH-" + mug.toString().substring(0, 8);
        reserve(reference, null, mug, 9).andExpect(status().isCreated());
        orderEvent("order.vendor-order-dispatched", Map.of("reference", reference, "variantIds", List.of(mug))).andExpect(status().isOk());
        levels(mug, 4, 0, 4);
        call(get(items() + "/" + mug + "/warehouses"), ownerToken, null)
                .andExpect(jsonPath("$.data", org.hamcrest.Matchers.hasSize(1))).andExpect(jsonPath("$.data[0].physical").value(4));

        // Damage is booked where it was found; history names the warehouses.
        call(post(items() + "/" + mug + "/movements"), ownerToken, Map.of("type", "DAMAGE", "quantity", 1, "reason", "Cracked", "warehouseId", pokhara))
                .andExpect(jsonPath("$.data.damaged").value(1));
        call(get(items() + "/" + mug + "/movements"), ownerToken, null)
                .andExpect(jsonPath("$.data.content[0].warehouseName").value("Pokhara shop"));

        // Pokhara still holds stock (and a damaged unit): it cannot close; the main warehouse never can.
        call(delete(base + "/" + pokhara + "/active"), ownerToken, null).andExpect(jsonPath("$.code").value("WAREHOUSE_NOT_EMPTY"));
        call(delete(base + "/" + main + "/active"), ownerToken, null).andExpect(jsonPath("$.code").value("DEFAULT_WAREHOUSE_REQUIRED"));
        // Making Pokhara the main one: new restocks go there.
        call(post(base + "/" + pokhara + "/main"), ownerToken, null).andExpect(jsonPath("$.data.main").value(true));
        move(mug, "RESTOCK", 2, null);
        call(get(base), ownerToken, null).andExpect(jsonPath("$.data[0].id").value(pokhara.toString()))
                .andExpect(jsonPath("$.data[0].units").value(5));
        // Another store's warehouse cannot be used.
        call(post(items() + "/" + mug + "/movements"), ownerToken, Map.of("type", "RESTOCK", "quantity", 1, "warehouseId", UUID.randomUUID()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("WAREHOUSE_NOT_FOUND"));
    }

    private static UUID uuid(JsonNode node) {
        return UUID.fromString(node.asString());
    }

    private ResultActions orderEvent(String type, Map<String, Object> payload) throws Exception {
        String event = json.writeValueAsString(Map.of("id", UUID.randomUUID(), "type", type, "aggregateId", payload.get("reference"),
                "source", "order-service", "occurredAt", Instant.now().toString(), "payload", payload));
        return mvc.perform(post("/internal/v1/events").contentType(MediaType.APPLICATION_JSON).content(event)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + InventoryTestSupport.serviceToken("order-service", "internal events.deliver")));
    }

    @Test
    void openingStockFromABulkImportLandsInTheNamedWarehousesOnce() throws Exception {
        String base = "/api/v1/inventory/vendors/" + vendor + "/warehouses";
        UUID cap = newVariant("IMP-CAP");
        UUID jug = newVariant("IMP-JUG");
        String code = "D" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        UUID depot = uuid(body(call(post(base), ownerToken, Map.of("name", "Depot", "code", code)).andExpect(status().isCreated()))
                .get("data").get("id"));
        UUID importId = UUID.randomUUID();
        Map<String, Object> payload = Map.of("importId", importId, "vendorId", vendor, "actor", owner.toString(), "lines", List.of(
                Map.of("variantId", cap, "warehouseCode", "MAIN", "quantity", 10),
                Map.of("variantId", cap, "warehouseCode", code.toLowerCase(), "quantity", 5),
                Map.of("variantId", jug, "warehouseCode", "NOPE", "quantity", 3),
                Map.of("variantId", jug, "warehouseCode", "DEPOT", "quantity", 2)));   // by its name
        String event = json.writeValueAsString(Map.of("id", UUID.randomUUID(), "type", "catalog.stock-imported", "aggregateId", importId,
                "source", "catalog-service", "occurredAt", Instant.now().toString(), "payload", payload));
        for (int i = 0; i < 2; i++) {   // delivered twice: counted once
            mvc.perform(post("/internal/v1/events").contentType(MediaType.APPLICATION_JSON).content(event)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + InventoryTestSupport.serviceToken("catalog-service", "internal events.deliver")))
                    .andExpect(status().isOk());
        }
        levels(cap, 15, 0, 15);
        levels(jug, 5, 0, 5);
        call(get(items() + "/" + jug + "/warehouses"), ownerToken, null)
                .andExpect(jsonPath("$.data[?(@.warehouseId == '" + depot + "')].physical").value(2));
        call(get(items() + "/" + cap + "/warehouses"), ownerToken, null)
                .andExpect(jsonPath("$.data[?(@.warehouseId == '" + depot + "')].physical").value(5));
        call(get(items() + "/" + jug + "/movements"), ownerToken, null)
                .andExpect(jsonPath("$.data.content[1].movementType").value("RESTOCK"))
                .andExpect(jsonPath("$.data.content[1].reason").value(org.hamcrest.Matchers.containsString("not found, booked to the main warehouse")));

        // An item inventory does not know yet: the whole event fails (and is delivered again later); nothing changes.
        String early = json.writeValueAsString(Map.of("id", UUID.randomUUID(), "type", "catalog.stock-imported", "aggregateId", importId,
                "source", "catalog-service", "occurredAt", Instant.now().toString(), "payload", Map.of("importId", UUID.randomUUID(),
                        "vendorId", vendor, "actor", owner.toString(), "lines", List.of(Map.of("variantId", cap, "warehouseCode", "MAIN", "quantity", 1),
                                Map.of("variantId", UUID.randomUUID(), "warehouseCode", "MAIN", "quantity", 1)))));
        int code2 = mvc.perform(post("/internal/v1/events").contentType(MediaType.APPLICATION_JSON).content(early)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + InventoryTestSupport.serviceToken("catalog-service", "internal events.deliver")))
                .andReturn().getResponse().getStatus();
        org.assertj.core.api.Assertions.assertThat(code2).isNotEqualTo(200);
        levels(cap, 15, 0, 15);
    }

    @Test
    void returnsAndCorrections() throws Exception {
        UUID scarf = newVariant("EW-SCARF-2");
        move(scarf, "RESTOCK", 5, null);

        // Resaleable return goes back on sale; damaged is recorded but not sellable; each return counts once (guide 5.6).
        String ret = "RT-" + scarf.toString().substring(0, 8);
        internal(post("/internal/v1/returns"), Map.of("reference", ret, "variantId", scarf, "quantity", 1, "resaleable", true))
                .andExpect(jsonPath("$.data.physical").value(6));
        internal(post("/internal/v1/returns"), Map.of("reference", ret, "variantId", scarf, "quantity", 1, "resaleable", true))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RETURN_ALREADY_RECORDED"));
        internal(post("/internal/v1/returns"), Map.of("reference", ret + "-B", "variantId", scarf, "quantity", 1, "resaleable", false))
                .andExpect(jsonPath("$.data.physical").value(6)).andExpect(jsonPath("$.data.damaged").value(1));

        // Manual changes need a reason (guide 5.5).
        move(scarf, "ADJUSTMENT", -1, null).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("REASON_REQUIRED"));
        move(scarf, "COUNT", 4, "Monthly count").andExpect(jsonPath("$.data.physical").value(4));

        // Physical stock may not drop below what open orders hold.
        reserve("SO-HOLD-" + scarf.toString().substring(0, 8), null, scarf, 3);
        move(scarf, "DAMAGE", 2, "Water damage").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("BELOW_RESERVED"));
        move(scarf, "DAMAGE", 1, "Water damage").andExpect(jsonPath("$.data.physical").value(3))
                .andExpect(jsonPath("$.data.damaged").value(2)).andExpect(jsonPath("$.data.available").value(0));
        // Damaged goods are cleared separately: repaired ones can be sold again, discarded ones are gone.
        move(scarf, "DAMAGE_REPAIRED", 3, "Dried").andExpect(status().isBadRequest());
        move(scarf, "DAMAGE_REPAIRED", 1, "Dried").andExpect(jsonPath("$.data.physical").value(4)).andExpect(jsonPath("$.data.damaged").value(1));
        move(scarf, "DAMAGE", 1, "Torn").andExpect(jsonPath("$.data.damaged").value(2));
        call(get(items() + "?damaged=true"), ownerToken, null).andExpect(jsonPath("$.data.content[0].damaged").value(2));
        move(scarf, "DAMAGE_DISPOSED", 2, "Binned").andExpect(jsonPath("$.data.physical").value(3)).andExpect(jsonPath("$.data.damaged").value(0));
        call(get(items() + "?damaged=true"), ownerToken, null).andExpect(jsonPath("$.data.content", org.hamcrest.Matchers.hasSize(0)));

        // Low-stock list.
        call(get(items() + "?lowStock=true"), ownerToken, null).andExpect(jsonPath("$.data.content[0].sku").value("EW-SCARF-2"));
        // The back office sees it across all stores, emptiest first; store owners may not.
        String admin = InventoryTestSupport.userToken(UUID.randomUUID(), Role.ADMIN);
        call(get("/api/v1/admin/inventory/low-stock"), admin, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.outOfStock").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.data.content[?(@.sku == 'EW-SCARF-2')].available").value(org.hamcrest.Matchers.hasItem(0)));
        call(get("/api/v1/admin/inventory/low-stock"), ownerToken, null).andExpect(status().isForbidden());
    }

    @Test
    void accessRules() throws Exception {
        UUID item = newVariant("X-1");
        // Another vendor's item looks absent.
        call(get("/api/v1/inventory/vendors/" + UUID.randomUUID() + "/items/" + item), ownerToken, null)
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("STOCK_ITEM_NOT_FOUND"));
        // Customers and wrong scopes are refused on the internal API.
        call(post("/internal/v1/reservations"), ownerToken, Map.of()).andExpect(status().isForbidden());
        mvc.perform(get("/internal/v1/stock").param("variantIds", item.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + InventoryTestSupport.serviceToken("x", "internal inventory.reserve")))
                .andExpect(status().isForbidden());
        // Order references are validated.
        reserve("bad ref!", null, item, 1).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("reference"));
    }

    // ---- helpers --------------------------------------------------------------------------------------------

    private String items() {
        return "/api/v1/inventory/vendors/" + vendor + "/items";
    }

    /** As if catalog-service announced a new variant. */
    private UUID newVariant(String sku) throws Exception {
        UUID variantId = UUID.randomUUID();
        String event = json.writeValueAsString(Map.of("id", UUID.randomUUID(), "type", "catalog.variant-created", "aggregateId", variantId,
                "source", "catalog-service", "occurredAt", Instant.now().toString(),
                "payload", Map.of("variantId", variantId, "productId", UUID.randomUUID(), "vendorId", vendor, "sku", sku)));
        mvc.perform(post("/internal/v1/events").contentType(MediaType.APPLICATION_JSON).content(event)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + InventoryTestSupport.serviceToken("catalog-service", "internal events.deliver")))
                .andExpect(status().isOk());
        return variantId;
    }

    private ResultActions move(UUID variant, String type, int quantity, String reason) throws Exception {
        Map<String, Object> body = new java.util.HashMap<>(Map.of("type", type, "quantity", quantity));
        if (reason != null) {
            body.put("reason", reason);
        }
        return call(post(items() + "/" + variant + "/movements"), ownerToken, body);
    }

    private ResultActions reserve(String reference, Instant expiresAt, UUID variant, int quantity) throws Exception {
        Map<String, Object> body = new java.util.HashMap<>(Map.of("reference", reference,
                "lines", List.of(Map.of("variantId", variant, "quantity", quantity))));
        if (expiresAt != null) {
            body.put("expiresAt", expiresAt.toString());
        }
        return internal(post("/internal/v1/reservations"), body);
    }

    private void levels(UUID variant, int physical, int reserved, int available) throws Exception {
        call(get(items() + "/" + variant), ownerToken, null)
                .andExpect(jsonPath("$.data.physical").value(physical))
                .andExpect(jsonPath("$.data.reserved").value(reserved))
                .andExpect(jsonPath("$.data.available").value(available));
    }

    private ResultActions internal(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return call(request, orders, body);
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
