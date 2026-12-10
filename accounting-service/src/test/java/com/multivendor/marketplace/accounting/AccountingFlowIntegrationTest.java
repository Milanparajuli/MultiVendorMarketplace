package com.multivendor.marketplace.accounting;

import com.multivendor.marketplace.accounting.calendar.BsCalendar;
import com.multivendor.marketplace.shared.kernel.security.Role;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AccountingTestSupport.class)
class AccountingFlowIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JsonMapper json;

    final String admin = AccountingTestSupport.userToken(UUID.randomUUID(), Role.ADMIN);
    final String financeA = AccountingTestSupport.userToken(UUID.randomUUID(), Role.FINANCE);
    final String financeB = AccountingTestSupport.userToken(UUID.randomUUID(), Role.FINANCE);

    @Test
    void bikramSambatDatesAndFiscalYearsAreRight() {
        // Known dates: new year 2082 and 2083, and Shrawan 1 (fiscal new year) 2081 and 2082.
        assertThat(BsCalendar.toBs(LocalDate.of(2025, 4, 14))).hasToString("2082-01-01");
        assertThat(BsCalendar.toBs(LocalDate.of(2026, 4, 14))).hasToString("2083-01-01");
        assertThat(BsCalendar.toBs(LocalDate.of(2024, 7, 16))).hasToString("2081-04-01");
        assertThat(BsCalendar.toBs(LocalDate.of(2025, 7, 17))).hasToString("2082-04-01");
        assertThat(BsCalendar.toBs(LocalDate.of(2025, 7, 16)).fiscalYear()).isEqualTo(2081);
        assertThat(BsCalendar.fiscalLabel(2082)).isEqualTo("2082/83");
        assertThat(BsCalendar.fiscalLabel(2099)).isEqualTo("2099/00");
        // Nepal time: 20:00 UTC on 16 July 2025 is already Shrawan 1 in Kathmandu.
        assertThat(BsCalendar.toBs(BsCalendar.nepalDate(Instant.parse("2025-07-16T20:00:00Z")))).hasToString("2082-04-01");
        for (LocalDate d = LocalDate.of(2013, 4, 14); d.isBefore(LocalDate.of(2032, 4, 1)); d = d.plusDays(1)) {
            assertThat(BsCalendar.toAd(BsCalendar.toBs(d))).isEqualTo(d);
        }
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> BsCalendar.toBs(LocalDate.of(2012, 1, 1)))
                .hasMessageContaining("outside");
    }

    /**
     * docs/working.txt ch. 13 with VAT: an order across three stores with a marketplace coupon, paid by eSewa and
     * Khalti, delivered, one item returned and refunded.
     */
    @Test
    void anOrderIsBookedAsAnAgentWithTheMarketplaceKeepingOnlyCommissionAndDelivery() throws Exception {
        call(put("/api/v1/admin/accounting/settings/tax"), financeA, Map.of("businessName", "Himal Bazaar", "businessAddress", "Kathmandu",
                "pan", "601234567", "vatRegistered", true, "vatRateBps", 1300, "invoicePrefix", "HB", "cbmsEnabled", false, "cashExpenseLimit", 50000, "cashTransactionCap", 500000))
                .andExpect(status().isForbidden());
        call(put("/api/v1/admin/accounting/settings/tax"), admin, Map.of("businessName", "Himal Bazaar", "businessAddress", "Kathmandu",
                "pan", "", "vatRegistered", true, "vatRateBps", 1300, "invoicePrefix", "HB", "cbmsEnabled", false, "cashExpenseLimit", 50000, "cashTransactionCap", 500000))
                .andExpect(jsonPath("$.code").value("PAN_REQUIRED"));
        call(put("/api/v1/admin/accounting/settings/tax"), admin, Map.of("businessName", "Himal Bazaar", "businessAddress", "Kathmandu",
                "pan", "601234567", "vatRegistered", true, "vatRateBps", 1300, "invoicePrefix", "HB", "cbmsEnabled", false, "cashExpenseLimit", 50000, "cashTransactionCap", 500000))
                .andExpect(status().isOk());

        LocalDate today = BsCalendar.nepalDate(Instant.now());
        String from = today.minusDays(1).toString();
        String to = today.plusDays(1).toString();
        JsonNode before = data(call(get("/api/v1/admin/accounting/reports/profit-and-loss?from=" + from + "&to=" + to), financeA, null));
        BigDecimal cashBefore = cash(today);

        UUID order = UUID.randomUUID();
        UUID tech = UUID.randomUUID();
        UUID crafts = UUID.randomUUID();
        UUID weaves = UUID.randomUUID();
        UUID partC = UUID.randomUUID();
        Instant now = Instant.now();
        deliver("payment.received", "payment-service", movement(UUID.randomUUID(), order, "ESEWA", "5000.00"));
        deliver("payment.received", "payment-service", movement(UUID.randomUUID(), order, "KHALTI", "4050.00"));
        Map<String, Object> partA = delivered(UUID.randomUUID(), order, tech, "TechNepal Store", "4000.00", "200.00", "400.00", now);
        deliver("order.vendor-order-delivered", "order-service", partA);
        deliver("order.vendor-order-delivered", "order-service", partA); // sent twice: booked once
        deliver("order.vendor-order-delivered", "order-service", delivered(UUID.randomUUID(), order, crafts, "Himalayan Crafts", "3000.00", "150.00", "240.00", now));
        deliver("order.vendor-order-delivered", "order-service", delivered(partC, order, weaves, "Everest Weaves", "2000.00", "100.00", "240.00", now));
        UUID returnId = UUID.randomUUID();
        deliver("order.return-received", "order-service", Map.of("returnId", returnId, "vendorId", weaves, "vendorOrderNumber", "HB-1001-C",
                "customerOrderId", order, "customerOrderNumber", "HB-1001", "goodsAmount", "2000.00", "refundAmount", "1900.00",
                "commissionAmount", "240.00", "receivedAt", now.toString()));
        deliver("payment.refunded", "payment-service", movement(UUID.randomUUID(), order, "ESEWA", "1900.00"));
        // Only order-service may announce deliveries.
        sendEvent("order.vendor-order-delivered", "payment-service", partA).andExpect(status().isForbidden());

        // What the marketplace earned: commission 640 (880 less the returned scarf's 240) and the delivery charge without
        // its VAT (500 / 1.13 = 442.48); its coupon cost 350 (450 less the scarf's 100).
        JsonNode after = data(call(get("/api/v1/admin/accounting/reports/profit-and-loss?from=" + from + "&to=" + to), financeA, null));
        assertThat(amount(after.get("income"), "4110").subtract(amount(before.get("income"), "4110"))).isEqualByComparingTo("640.00");
        assertThat(amount(after.get("income"), "4120").subtract(amount(before.get("income"), "4120"))).isEqualByComparingTo("442.48");
        assertThat(amount(after.get("expenses"), "5110").subtract(amount(before.get("expenses"), "5110"))).isEqualByComparingTo("350.00");

        // Who is owed what: the stores their earnings, Everest Weaves nothing after the return; the customer nothing.
        JsonNode stores = data(call(get("/api/v1/admin/accounting/reports/store-balances?asOf=" + today), financeA, null));
        assertThat(party(stores, tech)).isEqualByComparingTo("3600.00");
        assertThat(party(stores, crafts)).isEqualByComparingTo("2760.00");
        assertThat(party(stores, weaves)).isNull();
        JsonNode customer = data(call(get("/api/v1/admin/accounting/reports/ledger?account=2120&from=" + from + "&to=" + to + "&partyId=" + order),
                financeA, null));
        // Two payments, three deliveries, the delivery charge, the return and the refund.
        assertThat(customer.get("lines")).hasSize(8);
        assertThat(new BigDecimal(customer.get("closing").asString())).isEqualByComparingTo("0.00");
        assertThat(cash(today).subtract(cashBefore)).isEqualByComparingTo("7150.00");

        // The books balance, and the eSewa wallet received what eSewa paid in, less the refund.
        JsonNode sheet = data(call(get("/api/v1/admin/accounting/reports/balance-sheet?asOf=" + today), financeA, null));
        assertThat(new BigDecimal(sheet.get("totalAssets").asString()))
                .isEqualByComparingTo(new BigDecimal(sheet.get("totalLiabilities").asString()).add(new BigDecimal(sheet.get("totalEquity").asString())));
        JsonNode trial = data(call(get("/api/v1/admin/accounting/reports/trial-balance?from=" + from + "&to=" + to), financeA, null));
        BigDecimal debit = BigDecimal.ZERO;
        BigDecimal credit = BigDecimal.ZERO;
        for (JsonNode row : trial) {
            debit = debit.add(new BigDecimal(row.get("debit").asString()));
            credit = credit.add(new BigDecimal(row.get("credit").asString()));
        }
        assertThat(debit).isEqualByComparingTo(credit);
        JsonNode funds = data(call(get("/api/v1/admin/accounting/reports/funds?asOf=" + today), financeA, null));
        assertThat(new BigDecimal(funds.get("cash").asString())).isEqualByComparingTo(new BigDecimal(funds.get("heldForStores").asString())
                .add(new BigDecimal(funds.get("heldForCustomers").asString())).add(new BigDecimal(funds.get("taxesDue").asString()))
                .add(new BigDecimal(funds.get("marketplaceMoney").asString())));

        // Customers and stores never see the books.
        call(get("/api/v1/admin/accounting/accounts"), AccountingTestSupport.userToken(UUID.randomUUID(), Role.CUSTOMER), null)
                .andExpect(status().isForbidden());
        call(get("/api/v1/admin/accounting/accounts"), AccountingTestSupport.userToken(UUID.randomUUID(), Role.VENDOR_OWNER), null)
                .andExpect(status().isForbidden());
    }

    @Test
    void manualVouchersNeedASecondPersonAndCorrectionsAreReversals() throws Exception {
        LocalDate today = BsCalendar.nepalDate(Instant.now());
        Map<String, Object> hosting = Map.of("type", "PV", "counterparty", "WorldLink", "date", today.toString(), "reference", "WLINK-4411",
                "description", "Hosting and SMS bill",
                "lines", List.of(line("5230", "1000.00", "0.00"), line("1120", "0.00", "1000.00")));
        call(post("/api/v1/admin/accounting/vouchers"), financeA, Map.of("type", "PV", "counterparty", "WorldLink", "date", today.toString(), "description", "Wrong",
                "lines", List.of(line("5230", "1000.00", "0.00"), line("1120", "0.00", "999.00"))))
                .andExpect(jsonPath("$.code").value("ENTRY_NOT_BALANCED"));
        call(post("/api/v1/admin/accounting/vouchers"), financeA, Map.of("type", "PV", "counterparty", "A store", "date", today.toString(), "description", "Pay a store by hand",
                "lines", List.of(line("2110", "1000.00", "0.00"), line("1120", "0.00", "1000.00"))))
                .andExpect(jsonPath("$.code").value("SYSTEM_ACCOUNT_LOCKED"));
        String voucher = data(call(post("/api/v1/admin/accounting/vouchers"), financeA, hosting).andExpect(status().isCreated())).get("id").asString();
        call(post("/api/v1/admin/accounting/vouchers/" + voucher + "/approve"), financeA, null).andExpect(jsonPath("$.code").value("SAME_PERSON"));
        String entry = data(call(post("/api/v1/admin/accounting/vouchers/" + voucher + "/approve"), financeB, null).andExpect(status().isOk()))
                .get("id").asString();
        call(post("/api/v1/admin/accounting/vouchers/" + voucher + "/approve"), financeB, null).andExpect(jsonPath("$.code").value("DRAFT_ALREADY_DECIDED"));
        call(get("/api/v1/admin/accounting/journal/" + entry), financeA, null)
                .andExpect(jsonPath("$.data.kind").value("MANUAL"))
                .andExpect(jsonPath("$.data.number").value(org.hamcrest.Matchers.startsWith("PV-" + BsCalendar.fiscalLabel(BsCalendar.toBs(today).fiscalYear()))))
                .andExpect(jsonPath("$.data.entryDateBs").value(BsCalendar.toBs(today).toString()))
                .andExpect(jsonPath("$.data.lines.length()").value(2));

        // Never edited: reversed once, with a reason; the reversal itself cannot be reversed.
        String reversal = data(call(post("/api/v1/admin/accounting/journal/" + entry + "/reverse"), financeA,
                Map.of("date", today.toString(), "reason", "Bill was for another company"))).get("id").asString();
        call(post("/api/v1/admin/accounting/journal/" + entry + "/reverse"), financeA, Map.of("date", today.toString(), "reason", "Again"))
                .andExpect(jsonPath("$.code").value("ENTRY_ALREADY_REVERSED"));
        call(post("/api/v1/admin/accounting/journal/" + reversal + "/reverse"), financeA, Map.of("date", today.toString(), "reason", "Undo"))
                .andExpect(jsonPath("$.code").value("ENTRY_NOT_REVERSIBLE"));
        call(get("/api/v1/admin/accounting/journal/" + entry), financeA, null).andExpect(jsonPath("$.data.reversedBy").value(reversal));
        call(get("/api/v1/admin/accounting/journal/" + reversal), financeA, null)
                .andExpect(jsonPath("$.data.voucherType").value("RV"))
                .andExpect(jsonPath("$.data.lines[0].credit").value(1000.00));
    }

    @Test
    void vouchersFollowNepalPracticeAndCashLimits() throws Exception {
        LocalDate today = BsCalendar.nepalDate(Instant.now());
        String fy = BsCalendar.fiscalLabel(BsCalendar.toBs(today).fiscalYear());
        // The type follows the lines: a bank line makes this a payment, not a journal voucher.
        call(post("/api/v1/admin/accounting/vouchers"), financeA, Map.of("type", "JV", "date", today.toString(), "description", "Stationery",
                "lines", List.of(line("5240", "800.00", "0.00"), line("1120", "0.00", "800.00"))))
                .andExpect(jsonPath("$.code").value("VOUCHER_TYPE_MISMATCH"));
        call(post("/api/v1/admin/accounting/vouchers"), financeA, Map.of("type", "PV", "date", today.toString(), "description", "Stationery",
                "lines", List.of(line("5240", "800.00", "0.00"), line("1120", "0.00", "800.00"))))
                .andExpect(jsonPath("$.code").value("COUNTERPARTY_REQUIRED"));
        // Nepal Rastra Bank: no cash transaction above Rs 5 lakh.
        call(post("/api/v1/admin/accounting/vouchers"), financeA, Map.of("type", "PV", "counterparty", "Furniture house", "date", today.toString(),
                "description", "Office furniture", "lines", List.of(line("1520", "600000.00", "0.00"), line("1110", "0.00", "600000.00"))))
                .andExpect(jsonPath("$.code").value("CASH_LIMIT_EXCEEDED"));

        // Petty cash topped up from the bank: a contra voucher, in its own series.
        String contra = approve(Map.of("type", "CV", "date", today.toString(), "reference", "CHQ-1001", "instrumentNo", "1001",
                "description", "Petty cash top-up", "lines", List.of(line("1111", "70000.00", "0.00"), line("1120", "0.00", "70000.00"))));
        call(get("/api/v1/admin/accounting/journal/" + contra), financeA, null)
                .andExpect(jsonPath("$.data.number").value(org.hamcrest.Matchers.startsWith("CV-" + fy + "-")))
                .andExpect(jsonPath("$.data.voucherTitle").value("Contra voucher"))
                .andExpect(jsonPath("$.data.amountInWords").value("Rupees Seventy Thousand Only"));

        // Income Tax Act s.21: Rs 60,000 of fuel paid in cash at once is not deductible, so it is flagged.
        String fuel = approve(Map.of("type", "PV", "counterparty", "Sajha Petrol Pump", "date", today.toString(), "description", "Fuel for the year",
                "lines", List.of(line("5242", "60000.00", "0.00"), line("1111", "0.00", "60000.00"))));
        call(get("/api/v1/admin/accounting/journal/" + fuel), financeA, null)
                .andExpect(jsonPath("$.data.voucherType").value("PV"))
                .andExpect(jsonPath("$.data.counterparty").value("Sajha Petrol Pump"))
                .andExpect(jsonPath("$.data.cashOverLimit").value(true));
        call(get("/api/v1/admin/accounting/journal/" + contra), financeA, null).andExpect(jsonPath("$.data.cashOverLimit").value(false));
        JsonNode flagged = data(call(get("/api/v1/admin/accounting/journal?from=" + today + "&to=" + today + "&cashOverLimit=true"), financeA, null))
                .get("content");
        assertThat(flagged).anyMatch(e -> e.get("id").asString().equals(fuel)).noneMatch(e -> e.get("id").asString().equals(contra));
        assertThat(data(call(get("/api/v1/admin/accounting/journal?from=" + today + "&to=" + today + "&type=CV"), financeA, null)).get("content"))
                .allMatch(e -> e.get("voucherType").asString().equals("CV")).isNotEmpty();

        // A fine is booked as an expense but never deductible; the P&L groups office expenses.
        approve(Map.of("type", "JV", "date", today.toString(), "description", "Late filing fine (accrued)",
                "lines", List.of(line("5254", "500.00", "0.00"), line("2160", "0.00", "500.00"))));
        JsonNode pl = data(call(get("/api/v1/admin/accounting/reports/profit-and-loss?from=" + today + "&to=" + today), financeA, null));
        assertThat(pl.get("nonDeductible").decimalValue()).isGreaterThanOrEqualTo(new java.math.BigDecimal("60500.00"));
        assertThat(pl.get("expenseGroups")).anyMatch(g -> g.get("name").asString().equals("Office and administrative expenses"));
        assertThat(data(call(get("/api/v1/admin/accounting/accounts"), financeA, null)))
                .anyMatch(a -> a.get("code").asString().equals("5246") && a.get("name").asString().equals("Audit fee"))
                .anyMatch(a -> a.get("code").asString().equals("5254") && !a.get("taxDeductible").asBoolean());
    }

    private String approve(Map<String, Object> voucher) throws Exception {
        String id = data(call(post("/api/v1/admin/accounting/vouchers"), financeA, voucher).andExpect(status().isCreated())).get("id").asString();
        return data(call(post("/api/v1/admin/accounting/vouchers/" + id + "/approve"), financeB, null).andExpect(status().isOk())).get("id").asString();
    }

    @Test
    void closedMonthsTakeNothingAndLateEventsGoToTheNextOpenMonth() throws Exception {
        LocalDate today = BsCalendar.nepalDate(Instant.now());
        BsCalendar.BsDate bs = BsCalendar.toBs(today);
        // Needs an ended month earlier in this fiscal year: not in Shrawan itself.
        Assumptions.assumeTrue(bs.month() != 4);
        LocalDate shrawan1 = BsCalendar.toAd(new BsCalendar.BsDate(bs.fiscalYear(), 4, 1));
        LocalDate bhadra1 = BsCalendar.toAd(new BsCalendar.BsDate(bs.fiscalYear(), 5, 1));
        call(post("/api/v1/admin/accounting/vouchers"), financeA, Map.of("type", "RV", "counterparty", "Owner", "date", shrawan1.toString(), "description", "Owner's capital",
                "lines", List.of(line("1120", "50000.00", "0.00"), line("3110", "0.00", "50000.00")))).andExpect(status().isCreated());
        JsonNode periods = data(call(get("/api/v1/admin/accounting/periods"), financeA, null));
        String shrawan = null;
        String current = null;
        for (JsonNode p : periods) {
            if (p.get("startsOn").asString().equals(shrawan1.toString())) {
                shrawan = p.get("id").asString();
                assertThat(p.get("name").asString()).isEqualTo("Shrawan " + bs.fiscalYear());
            }
            if (!LocalDate.parse(p.get("startsOn").asString()).isAfter(today) && !LocalDate.parse(p.get("endsOn").asString()).isBefore(today)) {
                current = p.get("id").asString();
            }
        }
        call(post("/api/v1/admin/accounting/periods/" + current + "/close"), financeA, null).andExpect(jsonPath("$.code").value("PERIOD_NOT_OVER"));
        call(post("/api/v1/admin/accounting/periods/" + shrawan + "/close"), financeA, null).andExpect(jsonPath("$.code").value("VOUCHERS_PENDING"));
        for (JsonNode v : data(call(get("/api/v1/admin/accounting/vouchers?status=PENDING"), financeA, null))) {
            call(post("/api/v1/admin/accounting/vouchers/" + v.get("id").asString() + "/reject"), financeB, Map.of("note", "Not now"));
        }
        call(post("/api/v1/admin/accounting/periods/" + shrawan + "/close"), financeA, null).andExpect(status().isOk());
        call(post("/api/v1/admin/accounting/vouchers"), financeA, Map.of("type", "RV", "counterparty", "Bank", "date", shrawan1.toString(), "description", "Late",
                "lines", List.of(line("1120", "10.00", "0.00"), line("4190", "0.00", "10.00")))).andExpect(jsonPath("$.code").value("PERIOD_CLOSED"));

        // A payment confirmed late for Shrawan is booked on the first day of the next open month.
        UUID receipt = UUID.randomUUID();
        Map<String, Object> late = new java.util.HashMap<>(movement(receipt, UUID.randomUUID(), "KHALTI", "750.00"));
        late.put("occurredAt", shrawan1.atStartOfDay(BsCalendar.NEPAL).plusHours(10).toInstant().toString());
        deliver("payment.received", "payment-service", late);
        String reference = "TX-" + receipt.toString().substring(0, 8);
        assertThat(data(call(get("/api/v1/admin/accounting/journal?from=" + shrawan1 + "&to=" + bhadra1.minusDays(1) + "&q=" + reference),
                financeA, null)).get("content")).isEmpty();
        JsonNode booked = data(call(get("/api/v1/admin/accounting/journal?from=" + bhadra1 + "&to=" + bhadra1 + "&q=" + reference), financeA, null));
        assertThat(booked.get("content")).hasSize(1);
        assertThat(booked.get("content").get(0).get("entryDate").asString()).isEqualTo(bhadra1.toString());

        call(post("/api/v1/admin/accounting/periods/" + shrawan + "/reopen"), financeA, Map.of("reason", "Audit adjustment"))
                .andExpect(status().isForbidden());
        call(post("/api/v1/admin/accounting/periods/" + shrawan + "/reopen"), admin, Map.of("reason", "Audit adjustment"))
                .andExpect(status().isOk());
    }

    private static Map<String, Object> line(String account, String debit, String credit) {
        return Map.of("accountCode", account, "debit", debit, "credit", credit);
    }

    private static Map<String, Object> movement(UUID id, UUID order, String channel, String amount) {
        return Map.of("id", id, "orderId", order, "orderNumber", "HB-1001", "channel", channel, "amount", amount,
                "reference", "TX-" + id.toString().substring(0, 8), "occurredAt", Instant.now().toString());
    }

    private static Map<String, Object> delivered(UUID part, UUID order, UUID vendor, String name, String price, String discount,
                                                 String commission, Instant at) {
        BigDecimal net = new BigDecimal(price).subtract(new BigDecimal(discount));
        return Map.ofEntries(Map.entry("vendorOrderId", part), Map.entry("orderNumber", "HB-1001-" + name.charAt(0)),
                Map.entry("vendorId", vendor), Map.entry("vendorName", name), Map.entry("customerOrderId", order),
                Map.entry("customerOrderNumber", "HB-1001"), Map.entry("deliveredAt", at.toString()), Map.entry("deliveryCharge", "500.00"),
                Map.entry("lines", List.of(Map.of("lineTotal", price, "discountShare", discount, "netAmount", net.toPlainString(),
                        "commission", commission))));
    }

    private BigDecimal cash(LocalDate day) throws Exception {
        return new BigDecimal(data(call(get("/api/v1/admin/accounting/reports/funds?asOf=" + day), financeA, null)).get("cash").asString());
    }

    private static BigDecimal amount(JsonNode amounts, String code) {
        for (JsonNode a : amounts) {
            if (code.equals(a.get("code").asString())) {
                return new BigDecimal(a.get("amount").asString());
            }
        }
        return BigDecimal.ZERO;
    }

    private static BigDecimal party(JsonNode balances, UUID party) {
        for (JsonNode b : balances) {
            if (party.toString().equals(b.get("partyId").asString())) {
                return new BigDecimal(b.get("balance").asString());
            }
        }
        return null;
    }

    private void deliver(String type, String source, Map<String, Object> payload) throws Exception {
        sendEvent(type, source, payload).andExpect(status().isOk());
    }

    private ResultActions sendEvent(String type, String source, Map<String, Object> payload) throws Exception {
        String event = json.writeValueAsString(Map.of("id", UUID.randomUUID(), "type", type, "aggregateId", "x", "source", source,
                "occurredAt", Instant.now().toString(), "payload", payload));
        return mvc.perform(post("/internal/v1/events").contentType(MediaType.APPLICATION_JSON).content(event)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + AccountingTestSupport.serviceToken(source, "internal events.deliver")));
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
