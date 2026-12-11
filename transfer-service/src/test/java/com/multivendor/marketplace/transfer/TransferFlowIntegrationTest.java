package com.multivendor.marketplace.transfer;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.transfer.transfer.TransferService;
import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import com.multivendor.marketplace.shared.kernel.error.SimpleErrorCode;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccessErrorCode;
import com.multivendor.marketplace.transfer.client.InventoryClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A transfer from draft to receipt, and everything that may not happen on the way. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TransferTestSupport.class)
class TransferFlowIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JsonMapper json;
    @Autowired
    JdbcClient jdbc;
    @MockitoBean
    VendorAccess access;
    @MockitoBean
    InventoryClient inventory;

    final UUID vendor = UUID.randomUUID();
    final UUID owner = UUID.randomUUID();
    final UUID main = UUID.randomUUID();
    final UUID pokhara = UUID.randomUUID();
    final UUID mug = UUID.randomUUID();
    final UUID cap = UUID.randomUUID();
    String ownerToken;

    @BeforeEach
    void setUp() {
        ownerToken = TransferTestSupport.userToken(owner, Role.CUSTOMER, Role.VENDOR_OWNER);
        given(access.require(eq(vendor), any())).willAnswer(inv -> CurrentUser.require().id());
        stubCheck();
        given(inventory.dispatch(any(), any())).willReturn(ApiResponse.ok(List.of(), "ok"));
        given(inventory.receive(any(), any())).willReturn(ApiResponse.ok(List.of(), "ok"));
    }

    /** inventory knows both warehouses and every variant. */
    private void stubCheck() {
        org.mockito.BDDMockito.willAnswer(inv -> {
            InventoryClient.CheckRequest r = inv.getArgument(0);
            List<InventoryClient.Item> items = r.variantIds().stream()
                    .map(v -> new InventoryClient.Item(v, UUID.randomUUID(), v.equals(mug) ? "MUG-1" : "CAP-1", 10, 10)).toList();
            return ApiResponse.ok(new InventoryClient.Check(warehouse(r.fromWarehouseId()), warehouse(r.toWarehouseId()), items), "ok");
        }).given(inventory).check(any());
    }

    @Test
    void aTransferGoesFromDraftToReceivedWithDamageAndLoss() throws Exception {
        UUID id = draft(Map.of(mug, 5)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("DRAFT")).andExpect(jsonPath("$.data.number").value(org.hamcrest.Matchers.matchesPattern(com.multivendor.marketplace.shared.kernel.time.FiscalReference.FORMAT)))
                .andExpect(jsonPath("$.data.from.name").value("Main warehouse")).andExpect(jsonPath("$.data.lines[0].sku").value("MUG-1"))
                .andReturn().getResponse().getContentAsString().transform(this::id);

        // The draft changes freely; the second line is added.
        call(put(base() + "/" + id), body(main, pokhara, Map.of(mug, 6, cap, 4))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.units").value(10)).andExpect(jsonPath("$.data.lines.length()").value(2));

        call(post(base() + "/" + id + "/dispatch"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_TRANSIT")).andExpect(jsonPath("$.data.dispatchedBy").value(owner.toString()));
        String number = jdbc.sql("select number from transfers where id = :id").param("id", id).query(String.class).single();
        verify(inventory).dispatch(eq(number), eq(new InventoryClient.DispatchRequest(vendor, main, pokhara, owner,
                "Transfer " + number + ": MAIN to PKR", List.of(new InventoryClient.Line(mug, 6), new InventoryClient.Line(cap, 4)))));
        // Sent stock can no longer be edited or cancelled.
        call(put(base() + "/" + id), body(main, pokhara, Map.of(mug, 1))).andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
        call(post(base() + "/" + id + "/cancel"), Map.of("reason", "Changed my mind")).andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));

        // Every line once, never more than was sent.
        receive(id, List.of(arrival(mug, 6, 0))).andExpect(jsonPath("$.code").value("RECEIPT_LINES_MISMATCH"));
        receive(id, List.of(arrival(mug, 6, 1), arrival(cap, 4, 0))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("lines[0].received"));
        receive(id, List.of(arrival(mug, 5, 1), arrival(cap, 3, 0))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECEIVED")).andExpect(jsonPath("$.data.received").value(8))
                .andExpect(jsonPath("$.data.damaged").value(1)).andExpect(jsonPath("$.data.missing").value(1))
                .andExpect(jsonPath("$.data.lines[1].missing").value(1))
                .andExpect(jsonPath("$.data.history[*].toStatus").value(org.hamcrest.Matchers.contains(
                        "DRAFT", "DISPATCHING", "IN_TRANSIT", "RECEIVING", "RECEIVED")));
        verify(inventory).receive(eq(number), eq(new InventoryClient.ReceiveRequest(vendor, pokhara, owner,
                "Transfer " + number + ": MAIN to PKR", List.of(new InventoryClient.Arrival(mug, 5, 1), new InventoryClient.Arrival(cap, 3, 0)))));
        receive(id, List.of(arrival(mug, 5, 1), arrival(cap, 3, 0))).andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));

        // The list shows it with its totals; filters narrow it down.
        call(get(base() + "?status=RECEIVED&warehouseId=" + pokhara + "&q=" + number), null)
                .andExpect(jsonPath("$.data.content.length()").value(1)).andExpect(jsonPath("$.data.content[0].units").value(10))
                .andExpect(jsonPath("$.data.content[0].lineCount").value(2)).andExpect(jsonPath("$.data.content[0].received").value(8));
        call(get(base() + "?status=DRAFT"), null).andExpect(jsonPath("$.data.content.length()").value(0));
        assertThatThrownBy(() -> jdbc.sql("delete from transfer_status_history").update()).hasMessageContaining("append-only");
    }

    @Test
    void aRefusedDispatchGoesBackToDraftAndAnUnansweredOneCanBeRetried() throws Exception {
        UUID id = draftId(Map.of(mug, 3));
        willThrow(new BusinessException(new SimpleErrorCode("TRANSFER_STOCK_SHORT", HttpStatus.CONFLICT, "Short."), "Short.", List.of()))
                .given(inventory).dispatch(any(), any());
        call(post(base() + "/" + id + "/dispatch"), null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRANSFER_STOCK_SHORT"));
        fetch(id).andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.history[2].note").value("TRANSFER_STOCK_SHORT"));

        // No answer: the transfer stays DISPATCHING, cannot be cancelled, and the same call finishes it.
        willThrow(new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE)).given(inventory).dispatch(any(), any());
        call(post(base() + "/" + id + "/dispatch"), null).andExpect(status().isServiceUnavailable());
        fetch(id).andExpect(jsonPath("$.data.status").value("DISPATCHING"));
        call(post(base() + "/" + id + "/cancel"), Map.of("reason", "Wrong shop")).andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
        org.mockito.Mockito.reset(inventory);
        given(inventory.dispatch(any(), any())).willReturn(ApiResponse.ok(List.of(), "ok"));
        call(post(base() + "/" + id + "/dispatch"), null).andExpect(jsonPath("$.data.status").value("IN_TRANSIT"));

        // A receipt left half-way may only be retried with the same numbers.
        given(inventory.receive(any(), any())).willThrow(new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE));
        receive(id, List.of(arrival(mug, 3, 0))).andExpect(status().isServiceUnavailable());
        receive(id, List.of(arrival(mug, 2, 1))).andExpect(jsonPath("$.code").value("RECEIPT_IN_PROGRESS"));
        org.mockito.Mockito.reset(inventory);
        given(inventory.receive(any(), any())).willReturn(ApiResponse.ok(List.of(), "ok"));
        receive(id, List.of(arrival(mug, 3, 0))).andExpect(jsonPath("$.data.status").value("RECEIVED"));
    }

    @Test
    void draftsAreValidatedAndOnlyDraftsCanBeCancelled() throws Exception {
        draft(Map.of()).andExpect(status().isBadRequest());
        call(post(base()), create(body(main, main, Map.of(mug, 1)))).andExpect(jsonPath("$.code").value("SAME_WAREHOUSE"));
        call(post(base()), create(Map.of("fromWarehouseId", main, "toWarehouseId", pokhara,
                "lines", List.of(Map.of("variantId", mug, "quantity", 1), Map.of("variantId", mug, "quantity", 2)))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("lines[1].variantId"));
        draft(Map.of(mug, 0)).andExpect(status().isBadRequest());
        call(post(base()), create(Map.of("fromWarehouseId", main, "toWarehouseId", pokhara, "note", "<script>",
                "lines", List.of(Map.of("variantId", mug, "quantity", 1))))).andExpect(status().isBadRequest());
        // No requestId: a create cannot be told apart from its retry, so it is refused.
        call(post(base()), Map.of("transfer", body(main, pokhara, Map.of(mug, 1)))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("requestId"));
        // inventory's refusal (e.g. a closed warehouse) reaches the user as it is.
        willThrow(new BusinessException(new SimpleErrorCode("WAREHOUSE_INACTIVE", HttpStatus.UNPROCESSABLE_CONTENT, "Closed."),
                "Closed.", List.of())).given(inventory).check(any());
        draft(Map.of(mug, 1)).andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("WAREHOUSE_INACTIVE"));
        stubCheck();

        UUID id = draftId(Map.of(cap, 2));
        call(post(base() + "/" + id + "/cancel"), Map.of()).andExpect(status().isBadRequest());
        call(post(base() + "/" + id + "/cancel"), Map.of("reason", "Not needed")).andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelReason").value("Not needed"));
        call(post(base() + "/" + id + "/dispatch"), null).andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
        verify(inventory, never()).dispatch(any(), any());
    }

    @Test
    void onlyTheStoresTeamSeesItsTransfers() throws Exception {
        UUID id = draftId(Map.of(mug, 1));
        mvc.perform(get(base())).andExpect(status().isUnauthorized());
        mvc.perform(get(base()).header(HttpHeaders.AUTHORIZATION, "Bearer " + TransferTestSupport.serviceToken("inventory-service", "internal")))
                .andExpect(status().is4xxClientError());
        // Not a member: the store does not exist for them.
        UUID stranger = UUID.randomUUID();
        UUID otherStore = UUID.randomUUID();
        given(access.require(eq(otherStore), any())).willThrow(new BusinessException(VendorAccessErrorCode.VENDOR_NOT_FOUND));
        mvc.perform(get("/api/v1/transfers/vendors/" + otherStore + "/" + id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TransferTestSupport.userToken(stranger, Role.CUSTOMER)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("VENDOR_NOT_FOUND"));
        // A member of another store cannot reach this store's transfer through their own store.
        given(access.require(eq(otherStore), any())).willReturn(stranger);
        mvc.perform(get("/api/v1/transfers/vendors/" + otherStore + "/" + id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TransferTestSupport.userToken(stranger, Role.CUSTOMER)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("TRANSFER_NOT_FOUND"));
        mvc.perform(post("/api/v1/transfers/vendors/" + otherStore + "/" + id + "/dispatch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TransferTestSupport.userToken(stranger, Role.CUSTOMER)))
                .andExpect(jsonPath("$.code").value("TRANSFER_NOT_FOUND"));
        verify(inventory, never()).dispatch(any(), any());
    }

    @Test
    void aDraftDispatchedAndCancelledAtOnceEndsUpOneWayOnly() throws Exception {
        UUID id = draftId(Map.of(mug, 2));
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            boolean cancel = i % 2 == 0;
            results.add(pool.submit(() -> {
                start.await();
                return (cancel ? call(post(base() + "/" + id + "/cancel"), Map.of("reason", "Race"))
                        : call(post(base() + "/" + id + "/dispatch"), null)).andReturn().getResponse().getStatus();
            }));
        }
        start.countDown();
        for (Future<Integer> f : results) {
            assertThat(f.get()).isIn(200, 409, 422);
        }
        pool.shutdown();
        String status = jdbc.sql("select status from transfers where id = :id").param("id", id).query(String.class).single();
        assertThat(status).isIn("CANCELLED", "IN_TRANSIT");
        if (status.equals("CANCELLED")) {
            verify(inventory, never()).dispatch(any(), any());
        } else {
            verify(inventory, org.mockito.Mockito.atLeast(1)).dispatch(any(), any());
            assertThat(jdbc.sql("select count(*) from transfer_status_history where transfer_id = :id and to_status = 'CANCELLED'")
                    .param("id", id).query(Long.class).single()).isZero();
        }
    }

    @Test
    void theSameCreateSentTwiceOrAtOnceMakesOneTransfer() throws Exception {
        Map<String, Object> request = Map.of("requestId", UUID.randomUUID(), "transfer", body(main, pokhara, Map.of(mug, 2)));
        String first = call(post(base()), request).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        call(post(base()), request).andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(id(first).toString()));

        // A double click: eight identical requests at the same moment.
        Map<String, Object> clicked = Map.of("requestId", UUID.randomUUID(), "transfer", body(main, pokhara, Map.of(cap, 1)));
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> results = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            results.add(pool.submit(() -> {
                start.await();
                var response = call(post(base()), clicked).andReturn().getResponse();
                assertThat(response.getStatus()).isIn(200, 201);
                return id(response.getContentAsString()).toString();
            }));
        }
        start.countDown();
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (Future<String> f : results) {
            ids.add(f.get());
        }
        pool.shutdown();
        assertThat(ids).hasSize(1);
        assertThat(jdbc.sql("select count(*) from transfers where request_id = :r").param("r", clicked.get("requestId"))
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void eachStepAsksForItsOwnPermission() throws Exception {
        UUID id = draftId(Map.of(mug, 1));
        // A receiving clerk: may see transfers and record arrivals, nothing else.
        willThrow(new BusinessException(VendorAccessErrorCode.VENDOR_PERMISSION_DENIED)).given(access).require(eq(vendor), eq(TransferService.PERMISSION));
        call(post(base() + "/" + id + "/dispatch"), null).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("VENDOR_PERMISSION_DENIED"));
        call(post(base() + "/" + id + "/cancel"), Map.of("reason", "Not needed")).andExpect(status().isForbidden());
        fetch(id).andExpect(status().isOk());
        verify(access, org.mockito.Mockito.atLeastOnce()).require(vendor, TransferService.VIEW);
        org.mockito.BDDMockito.willAnswer(inv -> CurrentUser.require().id()).given(access).require(eq(vendor), eq(TransferService.PERMISSION));
        call(post(base() + "/" + id + "/dispatch"), null).andExpect(status().isOk());
        receive(id, List.of(arrival(mug, 1, 0))).andExpect(status().isOk());
        verify(access).require(vendor, TransferService.RECEIVE);
    }

    // ---- helpers --------------------------------------------------------------------------------------------

    private String base() {
        return "/api/v1/transfers/vendors/" + vendor;
    }

    private InventoryClient.Warehouse warehouse(UUID id) {
        return id.equals(main) ? new InventoryClient.Warehouse(id, "Main warehouse", "MAIN") : new InventoryClient.Warehouse(id, "Pokhara shop", "PKR");
    }

    private ResultActions draft(Map<UUID, Integer> lines) throws Exception {
        return call(post(base()), create(body(main, pokhara, lines)));
    }

    private UUID draftId(Map<UUID, Integer> lines) throws Exception {
        return id(draft(lines).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    /** A create request with a new requestId. */
    private static Map<String, Object> create(Map<String, Object> transfer) {
        return Map.of("requestId", UUID.randomUUID(), "transfer", transfer);
    }

    private Map<String, Object> body(UUID from, UUID to, Map<UUID, Integer> lines) {
        List<Map<String, Object>> list = new ArrayList<>();
        // mug first, so line positions are predictable.
        lines.entrySet().stream().sorted((a, b) -> a.getKey().equals(mug) ? -1 : b.getKey().equals(mug) ? 1 : 0)
                .forEach(e -> list.add(Map.of("variantId", e.getKey(), "quantity", e.getValue())));
        return Map.of("fromWarehouseId", from, "toWarehouseId", to, "note", "Weekly top-up", "lines", list);
    }

    private ResultActions receive(UUID id, List<Map<String, Object>> lines) throws Exception {
        return call(post(base() + "/" + id + "/receive"), Map.of("lines", lines));
    }

    private static Map<String, Object> arrival(UUID variant, int received, int damaged) {
        return Map.of("variantId", variant, "received", received, "damaged", damaged);
    }

    private ResultActions fetch(UUID id) throws Exception {
        return call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(base() + "/" + id), null);
    }

    private ResultActions call(MockHttpServletRequestBuilder request, Object body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private UUID id(String response) {
        return UUID.fromString(com.jayway.jsonpath.JsonPath.read(response, "$.data.id"));
    }
}
