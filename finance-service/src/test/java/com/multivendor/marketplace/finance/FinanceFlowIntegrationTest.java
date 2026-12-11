package com.multivendor.marketplace.finance;

import com.multivendor.marketplace.finance.client.AccountingClient;
import com.multivendor.marketplace.finance.client.VendorPayoutClient;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(FinanceTestSupport.class)
class FinanceFlowIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JsonMapper json;
    @Autowired
    JdbcClient jdbc;
    @MockitoBean
    VendorPayoutClient vendors;
    @MockitoBean
    AccountingClient accounting;
    @MockitoBean
    VendorAccess access;

    final String admin = FinanceTestSupport.userToken(UUID.randomUUID(), Role.ADMIN);
    final String financeA = FinanceTestSupport.userToken(UUID.randomUUID(), Role.FINANCE);
    final String financeB = FinanceTestSupport.userToken(UUID.randomUUID(), Role.FINANCE);
    final LocalDate today = LocalDate.now(ZoneId.of("Asia/Kathmandu"));
    final Instant past = Instant.now().minus(10, ChronoUnit.DAYS);
    final Instant future = Instant.now().plus(7, ChronoUnit.DAYS);

    @Test
    void storesArePaidOnceForWhatWasDeliveredPaidAndKept() throws Exception {
        UUID tech = UUID.randomUUID();     // verified account long ago: payable
        UUID crafts = UUID.randomUUID();   // no payout account: held
        UUID weaves = UUID.randomUUID();   // its order is not paid yet: not settled
        given(accounting.taxProfile()).willReturn(ApiResponse.ok(new AccountingClient.TaxProfile(true, 1300), "ok"));
        given(vendors.profile(tech)).willReturn(profile(tech, "Kathmandu Tech", true, past.minus(30, ChronoUnit.DAYS)));
        given(vendors.profile(crafts)).willReturn(profile(crafts, "Himalayan Crafts", false, null));
        given(vendors.profile(weaves)).willReturn(profile(weaves, "Everest Weaves", true, past));
        given(access.require(any(), eq("VIEW_FINANCE"))).willAnswer(inv -> CurrentUser.require().id());

        // One paid order with two stores; a second tech order still inside its return window; an unpaid weaves order.
        UUID order1 = UUID.randomUUID();
        UUID techPart = UUID.randomUUID();
        UUID craftsPart = UUID.randomUUID();
        deliver("order.placed", order1, Map.of("orderId", order1, "placedAt", past.toString(), "vendorOrders", List.of(
                part(techPart, tech, "Kathmandu Tech", "1000.00", "100.00"), part(craftsPart, crafts, "Himalayan Crafts", "2000.00", "200.00"))));
        deliver("order.payment-completed", order1, Map.of("orderId", order1));
        deliver("order.vendor-order-delivered", order1, delivered(techPart, tech, "Kathmandu Tech", order1, "1000.00", "100.00", past));
        deliver("order.vendor-order-delivered", order1, delivered(techPart, tech, "Kathmandu Tech", order1, "1000.00", "100.00", past));
        deliver("order.vendor-order-delivered", order1, delivered(craftsPart, crafts, "Himalayan Crafts", order1, "2000.00", "200.00", past));
        UUID order2 = UUID.randomUUID();
        deliver("order.payment-completed", order2, Map.of("orderId", order2));
        deliver("order.vendor-order-delivered", order2, delivered(UUID.randomUUID(), tech, "Kathmandu Tech", order2, "500.00", "50.00", future));
        UUID order3 = UUID.randomUUID();
        deliver("order.vendor-order-delivered", order3, delivered(UUID.randomUUID(), weaves, "Everest Weaves", order3, "300.00", "30.00", past));
        // A returned item: 200 of goods and its 20 of commission come off before settlement.
        Map<String, Object> returned = Map.of("returnId", UUID.randomUUID(), "vendorOrderId", techPart, "vendorId", tech,
                "vendorOrderNumber", "HB-T", "goodsAmount", "200.00", "commissionAmount", "20.00");
        deliver("order.return-received", order1, returned);
        deliver("order.return-received", order1, returned); // twice: applied once

        JsonNode summary = data(call(get("/api/v1/finance/vendors/" + tech + "/summary"), FinanceTestSupport.userToken(UUID.randomUUID(),
                Role.VENDOR_OWNER), null));
        assertThat(money(summary, "eligible")).isEqualByComparingTo("720.00");
        assertThat(money(summary, "onHold")).isEqualByComparingTo("450.00");

        // Prepared by one person, approved by another; one settlement at a time.
        String settlement = data(call(post("/api/v1/admin/finance/settlements"), financeA, null).andExpect(status().isCreated())).get("id").asString();
        call(post("/api/v1/admin/finance/settlements"), financeB, null).andExpect(jsonPath("$.code").value("SETTLEMENT_IN_PROGRESS"));
        JsonNode statements = data(call(get("/api/v1/admin/finance/settlements/" + settlement), financeA, null)).get("statements");
        JsonNode techStatement = statementOf(statements, tech);
        // 800 sold (after the return), 80 commission, 10.40 VAT on it: 709.60 to pay.
        assertThat(money(techStatement, "sales")).isEqualByComparingTo("800.00");
        assertThat(money(techStatement, "commission")).isEqualByComparingTo("80.00");
        assertThat(money(techStatement, "vatOnCommission")).isEqualByComparingTo("10.40");
        assertThat(money(techStatement, "grossPayable")).isEqualByComparingTo("709.60");
        assertThat(techStatement.get("tdsRateBps").asInt()).isEqualTo(100);
        assertThat(statementOf(statements, crafts).get("holdReason").asString()).isEqualTo("No verified payout account.");
        assertThat(statementOf(statements, weaves)).isNull();

        call(post("/api/v1/admin/finance/settlements/" + settlement + "/approve"), financeA, null).andExpect(jsonPath("$.code").value("SAME_PERSON"));
        call(post("/api/v1/admin/finance/settlements/" + settlement + "/approve"), financeB, null).andExpect(status().isOk());
        statements = data(call(get("/api/v1/admin/finance/settlements/" + settlement), financeA, null)).get("statements");
        String techId = statementOf(statements, tech).get("id").asString();
        String craftsId = statementOf(statements, crafts).get("id").asString();
        assertThat(statementOf(statements, tech).get("status").asString()).isEqualTo("PAYABLE");
        assertThat(statementOf(statements, crafts).get("status").asString()).isEqualTo("HELD");
        assertThat(jdbc.sql("select count(*) from outbox_events where event_type = 'finance.statement-approved' and payload ->> 'statementId' in (:ids)")
                .param("ids", List.of(techId, craftsId)).query(Integer.class).single()).isEqualTo(2);

        // Payouts: never more than is left, never dated ahead; TDS 1% withheld; a reference is used once.
        String payouts = "/api/v1/admin/finance/statements/" + techId + "/payouts";
        String ref = "ES" + System.nanoTime();
        call(post(payouts), financeA, payout("709.61", ref, today)).andExpect(jsonPath("$.code").value("PAYOUT_EXCEEDS_BALANCE"));
        call(post(payouts), financeA, payout("100.00", ref, today.plusDays(1))).andExpect(jsonPath("$.code").value("PAYOUT_DATE_INVALID"));
        call(post(payouts), financeA, payout("500.00", ref, today)).andExpect(status().isCreated());
        call(post(payouts), financeA, payout("100.00", ref.toLowerCase(), today)).andExpect(jsonPath("$.code").value("PAYOUT_REFERENCE_TAKEN"));
        String last = data(call(post(payouts), financeA, payout("209.60", ref + "B", today)).andExpect(status().isCreated())).get("id").asString();
        JsonNode paid = data(call(get("/api/v1/admin/finance/statements/" + techId), financeA, null));
        assertThat(paid.get("statement").get("status").asString()).isEqualTo("PAID");
        assertThat(money(paid.get("payouts").get(0), "tds")).isEqualByComparingTo("5.00");
        assertThat(money(paid.get("payouts").get(0), "net")).isEqualByComparingTo("495.00");
        assertThat(paid.get("earnings").get(0).get("stage").asString()).isEqualTo("PAID");

        // The second transfer bounced: owed again.
        call(post("/api/v1/admin/finance/payouts/" + last + "/failed"), financeA, Map.of("reason", "Wallet closed")).andExpect(status().isOk());
        call(post("/api/v1/admin/finance/payouts/" + last + "/failed"), financeA, Map.of("reason", "Again"))
                .andExpect(jsonPath("$.code").value("PAYOUT_ALREADY_FAILED"));
        JsonNode reopened = data(call(get("/api/v1/admin/finance/statements/" + techId), financeA, null));
        assertThat(reopened.get("statement").get("status").asString()).isEqualTo("PARTLY_PAID");
        assertThat(reopened.get("earnings").get(0).get("stage").asString()).isEqualTo("IN_SETTLEMENT");

        // A held statement is not paid until released.
        call(post("/api/v1/admin/finance/statements/" + craftsId + "/payouts"), financeA, payout("10.00", ref + "C", today))
                .andExpect(jsonPath("$.code").value("STATEMENT_NOT_PAYABLE"));
        call(post("/api/v1/admin/finance/statements/" + craftsId + "/release"), financeA, Map.of("note", "Account confirmed by phone"))
                .andExpect(status().isOk());
        call(post("/api/v1/admin/finance/statements/" + craftsId + "/hold"), financeA, Map.of("reason", "Dispute open")).andExpect(status().isOk());

        // A penalty must be negative; it waits for the store's next statement.
        call(post("/api/v1/admin/finance/adjustments"), financeA, Map.of("vendorId", tech, "kind", "PENALTY", "earning", "50.00",
                "description", "Late dispatch")).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        call(post("/api/v1/admin/finance/adjustments"), financeA, Map.of("vendorId", tech, "kind", "PENALTY", "earning", "-50.00",
                "description", "Late dispatch")).andExpect(status().isCreated());

        // The store sees its statement, its money, and nothing of another store's.
        String store = FinanceTestSupport.userToken(UUID.randomUUID(), Role.VENDOR_OWNER);
        JsonNode mine = data(call(get("/api/v1/finance/vendors/" + tech + "/statements/" + techId), store, null));
        assertThat(mine.get("payouts")).hasSize(2);
        call(get("/api/v1/finance/vendors/" + tech + "/statements/" + craftsId), store, null)
                .andExpect(jsonPath("$.code").value("STATEMENT_NOT_FOUND"));
        summary = data(call(get("/api/v1/finance/vendors/" + tech + "/summary"), store, null));
        // 720 + 450 delivered, less 10.40 VAT, 500 paid and the 50 penalty.
        assertThat(money(summary, "balance")).isEqualByComparingTo("609.60");
        assertThat(money(summary, "tdsWithheld")).isEqualByComparingTo("5.00");
        assertThat(money(summary, "openAdjustments")).isEqualByComparingTo("-50.00");

        // Reconciliation finds the store whose books disagree.
        given(accounting.storeBalances()).willReturn(ApiResponse.ok(List.of(
                new AccountingClient.StoreBalance(tech, "Kathmandu Tech", new BigDecimal("609.60")),
                new AccountingClient.StoreBalance(crafts, "Himalayan Crafts", new BigDecimal("1774.00")),
                new AccountingClient.StoreBalance(weaves, "Everest Weaves", new BigDecimal("200.00"))), "ok"));
        JsonNode recon = data(call(get("/api/v1/admin/finance/reconciliation"), financeA, null));
        JsonNode weavesRow = recon.get("differences").valueStream().filter(r -> weaves.toString().equals(r.get("vendorId").asString()))
                .findFirst().orElseThrow();
        assertThat(money(weavesRow, "difference")).isEqualByComparingTo("70.00");
        assertThat(recon.get("differences").valueStream().map(r -> r.get("vendorId").asString())).doesNotContain(tech.toString(), crafts.toString());

        // Once paid, the weaves order joins the next settlement; cancelling a draft frees everything in it.
        deliver("order.payment-completed", order3, Map.of("orderId", order3));
        String second = data(call(post("/api/v1/admin/finance/settlements"), financeA, null)).get("id").asString();
        JsonNode next = data(call(get("/api/v1/admin/finance/settlements/" + second), financeA, null)).get("statements");
        assertThat(money(statementOf(next, weaves), "grossPayable")).isEqualByComparingTo("266.10"); // 300 − 30 − 3.90 VAT
        assertThat(money(statementOf(next, tech), "adjustmentEarning")).isEqualByComparingTo("-50.00");
        call(post("/api/v1/admin/finance/settlements/" + second + "/cancel"), financeA, null).andExpect(status().isOk());
        assertThat(money(data(call(get("/api/v1/admin/finance/vendors/" + weaves + "/summary"), financeA, null)), "eligible"))
                .isEqualByComparingTo("270.00");

        // Customers and stores never run settlements.
        call(post("/api/v1/admin/finance/settlements"), store, null).andExpect(status().isForbidden());
    }

    @Test
    void anApprovedSponsorshipIsChargedOnTheNextStatementWithVat() throws Exception {
        UUID ads = UUID.randomUUID();
        given(accounting.taxProfile()).willReturn(ApiResponse.ok(new AccountingClient.TaxProfile(true, 1300), "ok"));
        given(vendors.profile(any())).willAnswer(inv -> profile(inv.getArgument(0), "Store", true, past.minus(30, ChronoUnit.DAYS)));
        UUID sponsorship = UUID.randomUUID();
        Map<String, Object> approved = new java.util.HashMap<>(Map.of("sponsorshipId", sponsorship, "vendorId", ads, "vendorName",
                "Pashmina House", "productId", UUID.randomUUID(), "title", "Pashmina shawl", "days", 7, "fee", "1400.00", "vat", "182.00"));
        approved.put("approvedAt", Instant.now().toString());
        for (int i = 0; i < 2; i++) {   // delivered twice: charged once
            String event = json.writeValueAsString(Map.of("id", UUID.randomUUID(), "type", "catalog.sponsorship-approved",
                    "aggregateId", sponsorship.toString(), "source", "catalog-service", "occurredAt", Instant.now().toString(), "payload", approved));
            mvc.perform(post("/internal/v1/events").contentType(MediaType.APPLICATION_JSON).content(event)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + FinanceTestSupport.serviceToken("catalog-service", "internal events.deliver")))
                    .andExpect(status().isOk());
        }
        assertThat(jdbc.sql("select count(*) from outbox_events where event_type = 'finance.adjustment-recorded' and payload ->> 'vendorId' = :v"
                        + " and payload ->> 'kind' = 'ADVERTISING'").param("v", ads.toString()).query(Integer.class).single()).isEqualTo(1);

        String settlement = data(call(post("/api/v1/admin/finance/settlements"), financeA, null).andExpect(status().isCreated())).get("id").asString();
        try {
            JsonNode statement = statementOf(data(call(get("/api/v1/admin/finance/settlements/" + settlement), financeA, null)).get("statements"), ads);
            assertThat(money(statement, "adjustmentEarning")).isEqualByComparingTo("-1400.00");
            assertThat(money(statement, "vatOnCommission")).isEqualByComparingTo("182.00");
            assertThat(money(statement, "grossPayable")).isEqualByComparingTo("-1582.00");   // carried to later sales
        } finally {
            call(post("/api/v1/admin/finance/settlements/" + settlement + "/cancel"), financeA, null).andExpect(status().isOk());
        }
    }

    @Test
    void financeSeesWhichStoresAreOwedTodayAndTheirUnpaidOrdersCashApartFromOnline() throws Exception {
        UUID pickles = UUID.randomUUID();
        // Cash on delivery, return window over, cash not handed in yet; paid online and ready; cash, still returnable.
        UUID codOrder = UUID.randomUUID();
        UUID onlineOrder = UUID.randomUUID();
        UUID recentOrder = UUID.randomUUID();
        UUID codPart = UUID.randomUUID();
        UUID onlinePart = UUID.randomUUID();
        UUID recentPart = UUID.randomUUID();
        deliver("order.placed", codOrder, Map.of("orderId", codOrder, "placedAt", past.toString(), "paymentMethod", "CASH_ON_DELIVERY",
                "vendorOrders", List.of(part(codPart, pickles, "Pokhara Pickles", "1000.00", "100.00"))));
        deliver("order.vendor-order-delivered", codOrder, delivered(codPart, pickles, "Pokhara Pickles", codOrder, "1000.00", "100.00", past));
        // Delivered seen before placed: the payment method still arrives.
        deliver("order.vendor-order-delivered", onlineOrder, delivered(onlinePart, pickles, "Pokhara Pickles", onlineOrder, "500.00", "50.00", past));
        deliver("order.placed", onlineOrder, Map.of("orderId", onlineOrder, "placedAt", past.toString(), "paymentMethod", "ESEWA",
                "vendorOrders", List.of(part(onlinePart, pickles, "Pokhara Pickles", "500.00", "50.00"))));
        deliver("order.payment-completed", onlineOrder, Map.of("orderId", onlineOrder));
        deliver("order.placed", recentOrder, Map.of("orderId", recentOrder, "placedAt", past.toString(), "paymentMethod", "CASH_ON_DELIVERY",
                "vendorOrders", List.of(part(recentPart, pickles, "Pokhara Pickles", "200.00", "20.00"))));
        deliver("order.payment-completed", recentOrder, Map.of("orderId", recentOrder));
        deliver("order.vendor-order-delivered", recentOrder, delivered(recentPart, pickles, "Pokhara Pickles", recentOrder, "200.00", "20.00", future));

        String url = "/api/v1/admin/finance/payouts-due";
        String schedule = "/api/v1/admin/finance/payout-schedule";
        String admin = FinanceTestSupport.userToken(UUID.randomUUID(), Role.ADMIN);
        call(get(url), FinanceTestSupport.userToken(UUID.randomUUID(), Role.VENDOR_OWNER), null).andExpect(status().isForbidden());
        jdbc.sql("delete from payout_schedule").update();
        // No payout days set: owed, but not due.
        JsonNode store = storeOf(data(call(get(url), financeA, null).andExpect(status().isOk())).get("stores"), pickles);
        assertThat(store.get("state").asString()).isEqualTo("NOT_DUE");
        assertThat(money(store, "sales")).isEqualByComparingTo("500.00");
        assertThat(money(store, "commission")).isEqualByComparingTo("50.00");
        assertThat(money(store, "toPay")).isEqualByComparingTo("450.00");
        assertThat(money(store, "awaitingCollection")).isEqualByComparingTo("900.00");
        assertThat(money(store, "inReturnWindow")).isEqualByComparingTo("180.00");
        assertThat(store.get("unpaidOrders").asInt()).isEqualTo(3);
        assertThat(store.get("lastPaidOn").isNull()).isTrue();

        // Only the admin sets the payout days. Today is one: due today.
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kathmandu"));
        call(put(schedule), financeA, Map.of("frequency", "WEEKLY", "weekdays", List.of(1))).andExpect(status().isForbidden());
        call(put(schedule), admin, Map.of("frequency", "WEEKLY", "weekdays", List.of())).andExpect(jsonPath("$.code").value("PAYOUT_SCHEDULE_INVALID"));
        call(put(schedule), admin, Map.of("frequency", "WEEKLY", "weekdays", List.of(today.getDayOfWeek().getValue())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.weekdays[0]").value(today.getDayOfWeek().getValue()));
        JsonNode summary = data(call(get(url), financeA, null));
        assertThat(summary.get("lastPayoutDay").asString()).isEqualTo(today.toString());
        assertThat(summary.get("nextPayoutDay").asString()).isEqualTo(today.plusWeeks(1).toString());
        store = storeOf(summary.get("stores"), pickles);
        assertThat(store.get("state").asString()).isEqualTo("DUE_TODAY");
        assertThat(summary.get("storesDue").asInt()).isPositive();

        // The payout day was yesterday and the store is still unpaid: overdue. Monthly on the 31st: the month's last day.
        call(put(schedule), admin, Map.of("frequency", "WEEKLY", "weekdays", List.of(today.minusDays(1).getDayOfWeek().getValue()))).andExpect(status().isOk());
        store = storeOf(data(call(get(url), financeA, null)).get("stores"), pickles);
        assertThat(store.get("state").asString()).isEqualTo("OVERDUE");
        assertThat(store.get("dueSince").asString()).isEqualTo(today.minusDays(1).toString());
        call(put(schedule), admin, Map.of("frequency", "MONTHLY", "monthDays", List.of(31))).andExpect(status().isOk());
        assertThat(data(call(get(url), financeA, null)).get("nextPayoutDay").asString())
                .isEqualTo((today.getDayOfMonth() == today.lengthOfMonth() ? today.plusMonths(1) : today).withDayOfMonth(
                        (today.getDayOfMonth() == today.lengthOfMonth() ? today.plusMonths(1) : today).lengthOfMonth()).toString());

        // The courier's cash is verified: it is ready too.
        deliver("order.payment-completed", codOrder, Map.of("orderId", codOrder));
        store = storeOf(data(call(get(url), financeA, null)).get("stores"), pickles);
        assertThat(money(store, "sales")).isEqualByComparingTo("1500.00");
        assertThat(money(store, "commission")).isEqualByComparingTo("150.00");
        assertThat(money(store, "toPay")).isEqualByComparingTo("1350.00");

        // The store's orders since it began (never paid yet), cash on delivery apart from online.
        JsonNode orders = data(call(get(url + "/" + pickles), financeA, null).andExpect(status().isOk()));
        assertThat(orders.get("vendorName").asString()).isEqualTo("Pokhara Pickles");
        assertThat(orders.get("orders").size()).isEqualTo(3);
        assertThat(money(orders, "cashOnDelivery")).isEqualByComparingTo("1080.00");
        assertThat(money(orders, "online")).isEqualByComparingTo("450.00");
        JsonNode online = orders.get("orders").valueStream().filter(o -> "ESEWA".equals(o.get("paymentMethod").asString())).findFirst().orElseThrow();
        assertThat(online.get("state").asString()).isEqualTo("READY_TO_SETTLE");
        assertThat(orders.get("orders").valueStream().filter(o -> "IN_RETURN_WINDOW".equals(o.get("state").asString())).count()).isEqualTo(1);
        // Out of the way of the other tests' settlements.
        jdbc.sql("delete from earnings where vendor_id = :v").param("v", pickles).update();
        jdbc.sql("delete from payout_schedule").update();
    }

    private static JsonNode storeOf(JsonNode stores, UUID vendor) {
        return stores.valueStream().filter(s -> vendor.toString().equals(s.get("vendorId").asString())).findFirst().orElseThrow();
    }

    @Test
    void tdsRatesChangeFromAFutureDateByAnAdministrator() throws Exception {
        Map<String, Object> rate = Map.of("effectiveFrom", today.plusDays(400).toString(), "rateBps", 150, "section", "s.95A");
        call(post("/api/v1/admin/finance/tds-rates"), financeA, rate).andExpect(status().isForbidden());
        call(post("/api/v1/admin/finance/tds-rates"), admin, Map.of("effectiveFrom", today.minusDays(1).toString(), "rateBps", 150,
                "section", "s.95A")).andExpect(jsonPath("$.code").value("TDS_RATE_IN_USE"));
        call(post("/api/v1/admin/finance/tds-rates"), admin, rate).andExpect(status().isOk());
        call(post("/api/v1/admin/finance/tds-rates"), admin, rate).andExpect(jsonPath("$.code").value("TDS_RATE_DATE_TAKEN"));
        assertThat(data(call(get("/api/v1/admin/finance/tds-rates"), financeA, null)).get(0).get("rateBps").asInt()).isEqualTo(150);
    }

    private ApiResponse<VendorPayoutClient.PayoutProfile> profile(UUID vendor, String name, boolean account, Instant verifiedAt) {
        return ApiResponse.ok(new VendorPayoutClient.PayoutProfile(vendor, name, "Kathmandu", "301234567", "ACTIVE",
                account ? new VendorPayoutClient.Account("ESEWA", name, "••••4321", null, null) : null, false, verifiedAt), "ok");
    }

    private static Map<String, Object> part(UUID part, UUID vendor, String name, String goods, String commission) {
        return Map.of("vendorOrderId", part, "vendorId", vendor, "vendorName", name, "vendorOrderNumber", "HB-" + name.charAt(0),
                "goodsSubtotal", goods, "commission", commission);
    }

    private static Map<String, Object> delivered(UUID part, UUID vendor, String name, UUID order, String goods, String commission,
                                                 Instant windowEnds) {
        return Map.of("vendorOrderId", part, "orderNumber", "HB-" + part.toString().substring(0, 6), "vendorId", vendor, "vendorName", name,
                "customerOrderId", order, "deliveredAt", Instant.now().minus(12, ChronoUnit.DAYS).toString(),
                "lines", List.of(Map.of("lineTotal", goods, "commission", commission, "returnWindowEndsAt", windowEnds.toString())));
    }

    private static Map<String, Object> payout(String gross, String reference, LocalDate on) {
        return Map.of("gross", gross, "method", "ESEWA", "reference", reference, "paidOn", on.toString());
    }

    private static JsonNode statementOf(JsonNode statements, UUID vendor) {
        return statements.valueStream().filter(s -> vendor.toString().equals(s.get("vendorId").asString())).findFirst().orElse(null);
    }

    private static BigDecimal money(JsonNode node, String field) {
        return new BigDecimal(node.get(field).asString());
    }

    private void deliver(String type, UUID aggregate, Map<String, Object> payload) throws Exception {
        String event = json.writeValueAsString(Map.of("id", UUID.randomUUID(), "type", type, "aggregateId", aggregate.toString(),
                "source", "order-service", "occurredAt", Instant.now().toString(), "payload", payload));
        mvc.perform(post("/internal/v1/events").contentType(MediaType.APPLICATION_JSON).content(event)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + FinanceTestSupport.serviceToken("order-service", "internal events.deliver")))
                .andExpect(status().isOk());
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private JsonNode data(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString()).get("data");
    }
}
