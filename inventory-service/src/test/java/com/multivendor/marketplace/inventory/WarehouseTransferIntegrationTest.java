package com.multivendor.marketplace.inventory;

import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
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
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** transfer-service's stock moves: out of the source on dispatch, into the destination on receipt, each once. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(InventoryTestSupport.class)
class WarehouseTransferIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JsonMapper json;
    @Autowired
    JdbcClient jdbc;
    @MockitoBean
    VendorAccess access;

    final UUID vendor = UUID.randomUUID();
    final UUID owner = UUID.randomUUID();
    final String transfers = InventoryTestSupport.serviceToken("transfer-service", "internal inventory.transfer");
    String ownerToken;
    UUID main;
    UUID pokhara;

    @BeforeEach
    void setUp() throws Exception {
        ownerToken = InventoryTestSupport.userToken(owner, Role.CUSTOMER, Role.VENDOR_OWNER);
        given(access.require(any(), any())).willAnswer(inv -> CurrentUser.require().id());
        String base = "/api/v1/inventory/vendors/" + vendor + "/warehouses";
        main = id(call(get(base), ownerToken, null), "$.data[0].id");
        pokhara = id(call(post(base), ownerToken, Map.of("name", "Pokhara shop", "code", "PKR-" + vendor.toString().substring(0, 4))), "$.data.id");
    }

    @Test
    void aStoreParcelsLeaveFromItsMainWarehouseOnTheMapOrElseAnotherOne() throws Exception {
        String base = "/api/v1/inventory/vendors/" + vendor + "/warehouses";
        String reader = InventoryTestSupport.serviceToken("order-service", "internal inventory.reserve inventory.read");
        // Nothing on the map yet: the store has no pickup point.
        call(get("/internal/v1/pickup-points").param("vendorIds", vendor.toString()), reader, null).andExpect(jsonPath("$.data", hasSize(0)));
        // Half a location is refused by the database rule; out-of-range values by validation.
        call(put(base + "/" + pokhara), ownerToken, Map.of("name", "Pokhara shop", "code", "PKR-" + vendor.toString().substring(0, 4),
                "latitude", 95, "longitude", 83.98)).andExpect(status().isBadRequest());
        call(put(base + "/" + pokhara), ownerToken, Map.of("name", "Pokhara shop", "code", "PKR-" + vendor.toString().substring(0, 4),
                "latitude", 28.2096, "longitude", 83.9856)).andExpect(jsonPath("$.data.latitude").value(28.2096));
        call(get("/internal/v1/pickup-points").param("vendorIds", vendor.toString()), reader, null)
                .andExpect(jsonPath("$.data[0].warehouseId").value(pokhara.toString()));
        // Once the main warehouse is on the map, parcels leave from there.
        call(put(base + "/" + main), ownerToken, Map.of("name", "Main warehouse", "code", "MAIN", "latitude", 27.7172, "longitude", 85.3240))
                .andExpect(status().isOk());
        call(get("/internal/v1/pickup-points").param("vendorIds", vendor.toString()), reader, null)
                .andExpect(jsonPath("$.data[0].warehouseId").value(main.toString())).andExpect(jsonPath("$.data[0].longitude").value(85.324));
    }

    @Test
    void unitsLeaveOnDispatchAndArriveOnReceiptWithDamageAndLoss() throws Exception {
        UUID mug = newVariant("TR-MUG");
        UUID cap = newVariant("TR-CAP");
        restock(mug, 10);
        restock(cap, 5);
        reserve("HB-TR-" + mug.toString().substring(0, 8), mug, 2);

        // The check names both warehouses and what can be sent (units held for orders cannot).
        internal(post("/internal/v1/transfers/check"), Map.of("vendorId", vendor, "fromWarehouseId", main, "toWarehouseId", pokhara,
                "variantIds", List.of(mug, cap)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.to.name").value("Pokhara shop"))
                .andExpect(jsonPath("$.data.items[?(@.sku == 'TR-MUG')].canSend").value(8));

        String ref = "TR-" + mug.toString().substring(0, 8);
        // Asking for the reserved units too: nothing moves and the short line is named.
        dispatch(ref, Map.of(mug, 9, cap, 5)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRANSFER_STOCK_SHORT")).andExpect(jsonPath("$.errors[0].field").value("lines[0].quantity"));
        levels(cap, 5, 5);

        dispatch(ref, Map.of(mug, 8, cap, 5)).andExpect(status().isOk());
        levels(mug, 2, 0);
        levels(cap, 0, 0);
        // A retry is harmless; the same number with other lines is refused.
        dispatch(ref, Map.of(mug, 8, cap, 5)).andExpect(status().isOk());
        levels(mug, 2, 0);
        dispatch(ref, Map.of(mug, 1)).andExpect(jsonPath("$.code").value("TRANSFER_REFERENCE_CONFLICT"));

        // More than was sent cannot arrive.
        receive(ref, List.of(arrival(mug, 9, 0))).andExpect(jsonPath("$.code").value("TRANSFER_RECEIPT_EXCEEDS_SENT"));
        // 6 mugs fine, 1 broken, 1 lost; 5 caps fine.
        receive(ref, List.of(arrival(mug, 6, 1), arrival(cap, 5, 0))).andExpect(status().isOk());
        receive(ref, List.of(arrival(mug, 6, 1), arrival(cap, 5, 0))).andExpect(status().isOk());
        receive(ref, List.of(arrival(mug, 7, 0), arrival(cap, 5, 0))).andExpect(jsonPath("$.code").value("TRANSFER_REFERENCE_CONFLICT"));
        levels(mug, 8, 6);
        levels(cap, 5, 5);
        call(get(items() + "/" + mug), ownerToken, null).andExpect(jsonPath("$.data.damaged").value(1));
        call(get(items() + "/" + mug + "/warehouses"), ownerToken, null)
                .andExpect(jsonPath("$.data[?(@.warehouseId == '" + pokhara + "')].physical").value(6))
                .andExpect(jsonPath("$.data[?(@.warehouseId == '" + pokhara + "')].damaged").value(1));
        call(get(items() + "/" + mug + "/movements"), ownerToken, null)
                .andExpect(jsonPath("$.data.content[0].movementType").value("TRANSFER_IN"))
                .andExpect(jsonPath("$.data.content[1].movementType").value("TRANSFER_OUT"));
    }

    @Test
    void refusesWhatTheStoreDoesNotOwnUndispatchedReceiptsAndOtherCallers() throws Exception {
        UUID scarf = newVariant("TR-SCARF");
        restock(scarf, 3);
        internal(post("/internal/v1/transfers/check"), Map.of("vendorId", vendor, "fromWarehouseId", main, "toWarehouseId", UUID.randomUUID(),
                "variantIds", List.of(scarf))).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("WAREHOUSE_NOT_FOUND"));
        internal(post("/internal/v1/transfers/check"), Map.of("vendorId", vendor, "fromWarehouseId", main, "toWarehouseId", pokhara,
                "variantIds", List.of(scarf, UUID.randomUUID()))).andExpect(jsonPath("$.code").value("STOCK_ITEM_NOT_FOUND"));
        internal(post("/internal/v1/transfers/check"), Map.of("vendorId", UUID.randomUUID(), "fromWarehouseId", main, "toWarehouseId", pokhara,
                "variantIds", List.of(scarf))).andExpect(jsonPath("$.code").value("WAREHOUSE_NOT_FOUND"));
        receive("TR-NEVER-SENT", List.of(arrival(scarf, 1, 0))).andExpect(jsonPath("$.code").value("TRANSFER_NOT_DISPATCHED"));
        call(post("/internal/v1/transfers/TR-X1/dispatch"), InventoryTestSupport.serviceToken("order-service", "internal inventory.reserve"),
                dispatchBody(Map.of(scarf, 1))).andExpect(status().isForbidden());
        call(post("/internal/v1/transfers/check"), ownerToken, Map.of()).andExpect(status().is4xxClientError());
    }

    @Test
    void theSameDispatchSentTwiceAtOnceTakesTheUnitsOnce() throws Exception {
        UUID bowl = newVariant("TR-BOWL");
        restock(bowl, 4);
        String ref = "TR-RACE-" + bowl.toString().substring(0, 8);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return dispatch(ref, Map.of(bowl, 3)).andReturn().getResponse().getStatus();
            }));
        }
        start.countDown();
        for (Future<Integer> f : results) {
            assertThat(f.get()).isEqualTo(200);
        }
        pool.shutdown();
        levels(bowl, 1, 1);
        assertThat(jdbc.sql("select count(*) from stock_movements where reference = :r").param("r", ref).query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void aTransferAndACustomerReachingForTheLastUnitAtOnceCannotBothGetIt() throws Exception {
        for (int round = 0; round < 5; round++) {
            UUID lamp = newVariant("TR-LAMP-" + round);
            restock(lamp, 1);
            String transfer = "TR-LAST-" + lamp.toString().substring(0, 8);
            String order = "HB-LAST-" + lamp.toString().substring(0, 8);
            CountDownLatch start = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            Future<Integer> sent = pool.submit(() -> {
                start.await();
                return dispatch(transfer, Map.of(lamp, 1)).andReturn().getResponse().getStatus();
            });
            Future<Integer> bought = pool.submit(() -> {
                start.await();
                return call(post("/internal/v1/reservations"), InventoryTestSupport.serviceToken("order-service", "internal inventory.reserve"),
                        Map.of("reference", order, "lines", List.of(Map.of("variantId", lamp, "quantity", 1)))).andReturn().getResponse().getStatus();
            });
            start.countDown();
            int sentStatus = sent.get();
            int boughtStatus = bought.get();
            pool.shutdown();
            // Exactly one wins; the other is told there is nothing left (409), and the numbers stay consistent.
            assertThat(List.of(sentStatus, boughtStatus)).containsExactlyInAnyOrder(sentStatus == 200 ? 200 : 409, sentStatus == 200 ? 409 : 201);
            if (sentStatus == 200) {
                levels(lamp, 0, 0);
            } else {
                call(get(items() + "/" + lamp), ownerToken, null).andExpect(jsonPath("$.data.physical").value(1))
                        .andExpect(jsonPath("$.data.reserved").value(1)).andExpect(jsonPath("$.data.available").value(0));
            }
            assertWarehousesAddUp(lamp);
        }
    }

    @Test
    void twoTransfersForTheSameUnitsAtOnceSendThemOnlyOnce() throws Exception {
        UUID vase = newVariant("TR-VASE");
        restock(vase, 3);
        int transfers = 6;
        ExecutorService pool = Executors.newFixedThreadPool(transfers);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < transfers; i++) {
            String ref = "TR-VASE-" + i + "-" + vase.toString().substring(0, 8);
            results.add(pool.submit(() -> {
                start.await();
                return dispatch(ref, Map.of(vase, 2)).andReturn().getResponse().getStatus();
            }));
        }
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : results) {
            statuses.add(f.get());
        }
        pool.shutdown();
        // 3 units, 2 per transfer: only one transfer can go; the others are refused and nothing goes negative.
        assertThat(statuses.stream().filter(s -> s == 200).count()).isEqualTo(1);
        assertThat(statuses.stream().filter(s -> s == 409).count()).isEqualTo(transfers - 1);
        levels(vase, 1, 1);
        assertWarehousesAddUp(vase);
    }

    /** The per-warehouse units always add up to the variant's totals. */
    private void assertWarehousesAddUp(UUID variant) {
        var totals = jdbc.sql("select physical, damaged from stock_items where variant_id = :v").param("v", variant)
                .query((rs, n) -> List.of(rs.getInt(1), rs.getInt(2))).single();
        var inWarehouses = jdbc.sql("select coalesce(sum(physical), 0), coalesce(sum(damaged), 0) from warehouse_stock where variant_id = :v")
                .param("v", variant).query((rs, n) -> List.of(rs.getInt(1), rs.getInt(2))).single();
        assertThat(inWarehouses).isEqualTo(totals);
    }

    // ---- helpers --------------------------------------------------------------------------------------------

    private ResultActions dispatch(String reference, Map<UUID, Integer> lines) throws Exception {
        return internal(post("/internal/v1/transfers/" + reference + "/dispatch"), dispatchBody(lines));
    }

    private Map<String, Object> dispatchBody(Map<UUID, Integer> lines) {
        List<Map<String, Object>> body = new ArrayList<>();
        // Sorted so the field index in error responses is predictable.
        lines.entrySet().stream().sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
                .forEach(e -> body.add(Map.of("variantId", e.getKey(), "quantity", e.getValue())));
        return Map.of("vendorId", vendor, "fromWarehouseId", main, "toWarehouseId", pokhara, "actorId", owner, "note", "Weekly top-up",
                "lines", body);
    }

    private ResultActions receive(String reference, List<Map<String, Object>> lines) throws Exception {
        return internal(post("/internal/v1/transfers/" + reference + "/receive"),
                Map.of("vendorId", vendor, "toWarehouseId", pokhara, "actorId", owner, "lines", lines));
    }

    private static Map<String, Object> arrival(UUID variant, int received, int damaged) {
        return Map.of("variantId", variant, "received", received, "damaged", damaged);
    }

    private String items() {
        return "/api/v1/inventory/vendors/" + vendor + "/items";
    }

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

    private void restock(UUID variant, int quantity) throws Exception {
        call(post(items() + "/" + variant + "/movements"), ownerToken, Map.of("type", "RESTOCK", "quantity", quantity, "warehouseId", main))
                .andExpect(status().isOk());
    }

    private void reserve(String reference, UUID variant, int quantity) throws Exception {
        call(post("/internal/v1/reservations"), InventoryTestSupport.serviceToken("order-service", "internal inventory.reserve"),
                Map.of("reference", reference, "lines", List.of(Map.of("variantId", variant, "quantity", quantity))))
                .andExpect(status().isCreated());
    }

    /** Total units and units that can be sold. */
    private void levels(UUID variant, int physical, int available) throws Exception {
        call(get(items() + "/" + variant), ownerToken, null)
                .andExpect(jsonPath("$.data.physical").value(physical)).andExpect(jsonPath("$.data.available").value(available));
    }

    private ResultActions internal(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return call(request, transfers, body);
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private UUID id(ResultActions result, String path) throws Exception {
        String body = result.andReturn().getResponse().getContentAsString();
        return UUID.fromString(com.jayway.jsonpath.JsonPath.read(body, path));
    }
}
