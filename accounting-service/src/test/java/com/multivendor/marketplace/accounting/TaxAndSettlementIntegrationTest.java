package com.multivendor.marketplace.accounting;

import com.multivendor.marketplace.accounting.calendar.BsCalendar;
import com.multivendor.marketplace.accounting.invoice.AmountInWords;
import com.multivendor.marketplace.shared.kernel.security.Role;
import org.junit.jupiter.api.BeforeEach;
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
class TaxAndSettlementIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JsonMapper json;
    @Autowired
    org.springframework.jdbc.core.simple.JdbcClient jdbc;

    final String admin = AccountingTestSupport.userToken(UUID.randomUUID(), Role.ADMIN);
    final String financeA = AccountingTestSupport.userToken(UUID.randomUUID(), Role.FINANCE);
    final String financeB = AccountingTestSupport.userToken(UUID.randomUUID(), Role.FINANCE);
    final LocalDate today = BsCalendar.nepalDate(Instant.now());

    @BeforeEach
    void vatRegistered() throws Exception {
        call(put("/api/v1/admin/accounting/settings/tax"), admin, Map.of("businessName", "Himal Bazaar", "businessAddress", "Kathmandu",
                "pan", "601234567", "vatRegistered", true, "vatRateBps", 1300, "invoicePrefix", "HB", "cbmsEnabled", false, "cashExpenseLimit", 50000, "cashTransactionCap", 500000))
                .andExpect(status().isOk());
    }

    @Test
    void theCurrentFiscalYearIsListedBeforeAnythingIsPosted() throws Exception {
        JsonNode periods = data(call(get("/api/v1/admin/accounting/periods"), financeA, null));
        assertThat(periods.valueStream().anyMatch(p -> !LocalDate.parse(p.get("startsOn").asString()).isAfter(today)
                && !LocalDate.parse(p.get("endsOn").asString()).isBefore(today))).isTrue();
    }

    @Test
    void amountsAreWrittenInLakhAndCrore() {
        assertThat(AmountInWords.of(new BigDecimal("113.00"))).isEqualTo("Rupees One Hundred Thirteen Only");
        assertThat(AmountInWords.of(new BigDecimal("123456.50")))
                .isEqualTo("Rupees One Lakh Twenty Three Thousand Four Hundred Fifty Six and Fifty Paisa Only");
        assertThat(AmountInWords.of(new BigDecimal("25000000"))).isEqualTo("Rupees Two Crore Fifty Lakh Only");
        assertThat(AmountInWords.of(BigDecimal.ZERO)).isEqualTo("Rupees Zero Only");
    }

    @Test
    void settlementEventsMoveStoreBalancesAndIssueTaxDocuments() throws Exception {
        UUID vendor = UUID.randomUUID();
        UUID order = UUID.randomUUID();
        String orderNumber = "HB-" + order.toString().substring(0, 6);
        // Delivered: 1000 of goods, 100 commission; the 113 delivery charge holds 13 of VAT.
        deliver("order.vendor-order-delivered", "order-service", Map.ofEntries(Map.entry("vendorOrderId", UUID.randomUUID()),
                Map.entry("orderNumber", orderNumber + "-A"), Map.entry("vendorId", vendor), Map.entry("vendorName", "Pashmina House"),
                Map.entry("customerOrderId", order), Map.entry("customerOrderNumber", orderNumber), Map.entry("deliveredAt", Instant.now().toString()),
                Map.entry("deliveryCharge", "113.00"), Map.entry("buyerName", "Sita Sharma"), Map.entry("buyerAddress", "Lalitpur"),
                Map.entry("paymentMethod", "ESEWA"),
                Map.entry("lines", List.of(Map.of("lineTotal", "1000.00", "discountShare", "0.00", "netAmount", "1000.00", "commission", "100.00")))));
        assertThat(storeBalance(vendor)).isEqualByComparingTo("900.00");

        JsonNode customerInvoice = invoiceTo(order);
        assertThat(customerInvoice.get("kind").asString()).isEqualTo("TAX_INVOICE");
        assertThat(customerInvoice.get("number").asString()).startsWith("HB-" + BsCalendar.fiscalLabel(BsCalendar.toBs(today).fiscalYear()) + "-");
        assertThat(new BigDecimal(customerInvoice.get("taxableAmount").asString())).isEqualByComparingTo("100.00");
        assertThat(new BigDecimal(customerInvoice.get("vatAmount").asString())).isEqualByComparingTo("13.00");

        // Approved statement: 13 VAT on the commission is charged to the store; a commission tax invoice is issued to it.
        UUID statement = UUID.randomUUID();
        Map<String, Object> approved = Map.of("statementId", statement, "settlementNumber", "ST-1", "vendorId", vendor, "vendorName",
                "Pashmina House", "vendorPan", "301234567", "vendorAddress", "Thamel", "commission", "100.00", "vat", "13.00",
                "vatRateBps", 1300, "approvedAt", Instant.now().toString());
        deliver("finance.statement-approved", "finance-service", approved);
        deliver("finance.statement-approved", "finance-service", approved); // twice: booked and invoiced once
        assertThat(storeBalance(vendor)).isEqualByComparingTo("887.00");
        JsonNode commissionInvoice = invoiceTo(vendor);
        assertThat(commissionInvoice.get("buyerPan").asString()).isEqualTo("301234567");
        assertThat(new BigDecimal(commissionInvoice.get("total").asString())).isEqualByComparingTo("113.00");
        assertThat(data(call(get(salesBook()), financeA, null)).valueStream()
                .filter(i -> vendor.toString().equals(i.get("buyerId").asString()))).hasSize(1);

        // Paid 500 with 1% TDS: the store's payable falls by 500, eSewa by 495, IRD is owed 5.
        UUID payout = UUID.randomUUID();
        deliver("finance.payout-recorded", "finance-service", Map.ofEntries(Map.entry("payoutId", payout), Map.entry("statementId", statement),
                Map.entry("vendorId", vendor), Map.entry("vendorName", "Pashmina House"), Map.entry("vendorPan", "301234567"),
                Map.entry("gross", "500.00"), Map.entry("tds", "5.00"), Map.entry("tdsRateBps", 100), Map.entry("net", "495.00"),
                Map.entry("method", "ESEWA"), Map.entry("reference", "ES-" + payout.toString().substring(0, 8)), Map.entry("paidOn", today.toString())));
        assertThat(storeBalance(vendor)).isEqualByComparingTo("387.00");
        JsonNode tds = tdsFor(vendor);
        assertThat(new BigDecimal(tds.get("tds").asString())).isEqualByComparingTo("5.00");
        assertThat(tds.get("status").asString()).isEqualTo("WITHHELD");

        // The payout bounced: owed again, and no TDS is due on it.
        deliver("finance.payout-failed", "finance-service", Map.of("payoutId", payout, "vendorId", vendor, "vendorName", "Pashmina House",
                "gross", "500.00", "tds", "5.00", "net", "495.00", "method", "ESEWA", "reason", "Wallet closed", "failedAt", Instant.now().toString()));
        assertThat(storeBalance(vendor)).isEqualByComparingTo("887.00");
        assertThat(tdsFor(vendor).get("status").asString()).isEqualTo("CANCELLED");

        // A 50 penalty is other income.
        deliver("finance.adjustment-recorded", "finance-service", Map.of("adjustmentId", UUID.randomUUID(), "vendorId", vendor, "vendorName",
                "Pashmina House", "kind", "PENALTY", "earning", "-50.00", "description", "Late dispatch", "at", Instant.now().toString()));
        assertThat(storeBalance(vendor)).isEqualByComparingTo("837.00");

        // A sponsored listing's fee is advertising income (its VAT comes with the next statement).
        UUID ad = UUID.randomUUID();
        deliver("finance.adjustment-recorded", "finance-service", Map.of("adjustmentId", ad, "vendorId", vendor, "vendorName",
                "Pashmina House", "kind", "ADVERTISING", "earning", "-100.00", "description", "Sponsored listing", "at", Instant.now().toString()));
        assertThat(storeBalance(vendor)).isEqualByComparingTo("737.00");
        assertThat(jdbc.sql("""
                        select a.code from journal_lines l join journal_entries e on e.id = l.entry_id join accounts a on a.id = l.account_id
                        where e.source_id = :id and l.credit > 0""").param("id", ad.toString()).query(String.class).single()).isEqualTo("4130");
        deliver("finance.adjustment-recorded", "finance-service", Map.of("adjustmentId", UUID.randomUUID(), "vendorId", vendor, "vendorName",
                "Pashmina House", "kind", "CORRECTION", "earning", "100.00", "description", "Ad refunded", "at", Instant.now().toString()));
        assertThat(storeBalance(vendor)).isEqualByComparingTo("837.00");

        // finance-service reads the same numbers; only with accounting.read.
        String service = AccountingTestSupport.serviceToken("finance-service", "internal accounting.read");
        JsonNode internal = data(call(get("/internal/v1/accounting/store-balances"), service, null));
        assertThat(new BigDecimal(internal.valueStream().filter(b -> vendor.toString().equals(b.get("partyId").asString())).findFirst()
                .orElseThrow().get("balance").asString())).isEqualByComparingTo("837.00");
        call(get("/internal/v1/accounting/tax-profile"), service, null).andExpect(jsonPath("$.data.vatRegistered").value(true))
                .andExpect(jsonPath("$.data.vatRateBps").value(1300));
        call(get("/internal/v1/accounting/tax-profile"), AccountingTestSupport.serviceToken("order-service", "internal"), null)
                .andExpect(status().isForbidden());
        // Only finance-service may announce settlements.
        sendEvent("finance.adjustment-recorded", "order-service", Map.of()).andExpect(status().isForbidden());
    }

    @Test
    void invoicesArePrintedAsCopiesAndCorrectedByCreditNotes() throws Exception {
        UUID order = UUID.randomUUID();
        deliver("order.vendor-order-delivered", "order-service", Map.ofEntries(Map.entry("vendorOrderId", UUID.randomUUID()),
                Map.entry("orderNumber", "HB-P-A"), Map.entry("vendorId", UUID.randomUUID()), Map.entry("vendorName", "Store"),
                Map.entry("customerOrderId", order), Map.entry("customerOrderNumber", "HB-P"), Map.entry("deliveredAt", Instant.now().toString()),
                Map.entry("deliveryCharge", "113.00"), Map.entry("buyerName", "Ram"), Map.entry("paymentMethod", "CASH_ON_DELIVERY"),
                Map.entry("lines", List.of(Map.of("lineTotal", "500.00", "discountShare", "0.00", "netAmount", "500.00", "commission", "50.00")))));
        String id = invoiceTo(order).get("id").asString();

        JsonNode first = data(call(get("/api/v1/admin/accounting/tax/invoices/" + id), financeA, null));
        assertThat(first.get("copyLabel").isNull()).isTrue();
        assertThat(first.get("amountInWords").asString()).isEqualTo("Rupees One Hundred Thirteen Only");
        assertThat(first.get("sellerPan").asString()).isEqualTo("601234567");
        assertThat(first.get("lines")).hasSize(1);
        call(post("/api/v1/admin/accounting/tax/invoices/" + id + "/print"), financeA, null).andExpect(jsonPath("$.data.printCount").value(1));
        call(post("/api/v1/admin/accounting/tax/invoices/" + id + "/print"), financeA, null).andExpect(jsonPath("$.data.printCount").value(2));
        assertThat(data(call(get("/api/v1/admin/accounting/tax/invoices/" + id), financeA, null)).get("copyLabel").asString())
                .isEqualTo("Copy of original — 2");

        // Half the delivery credited: 50 + 6.50 VAT; never more than the invoice.
        JsonNode note = data(call(post("/api/v1/admin/accounting/tax/invoices/" + id + "/credit-notes"), financeA,
                Map.of("taxableAmount", "50.00", "reason", "Late delivery")));
        JsonNode credit = data(call(get("/api/v1/admin/accounting/tax/invoices/" + note.get("id").asString()), financeA, null)).get("invoice");
        assertThat(credit.get("kind").asString()).isEqualTo("CREDIT_NOTE");
        assertThat(credit.get("number").asString()).startsWith("HB-CN-");
        assertThat(credit.get("originalInvoiceId").asString()).isEqualTo(id);
        assertThat(new BigDecimal(credit.get("vatAmount").asString())).isEqualByComparingTo("6.50");
        call(post("/api/v1/admin/accounting/tax/invoices/" + id + "/credit-notes"), financeA, Map.of("taxableAmount", "50.01", "reason", "Again"))
                .andExpect(jsonPath("$.code").value("CREDIT_EXCEEDS_INVOICE"));
        call(post("/api/v1/admin/accounting/tax/invoices/" + note.get("id").asString() + "/credit-notes"), financeA,
                Map.of("taxableAmount", "1.00", "reason", "Note of a note")).andExpect(jsonPath("$.code").value("NOT_CREDITABLE"));
    }

    @Test
    void billsClaimInputVatWithholdTdsAndTaxesAreDeposited() throws Exception {
        String suffix = String.valueOf(System.nanoTime() % 1_000_000_000L);
        String pan = "%09d".formatted(Long.parseLong(suffix));
        UUID plain = id(call(post("/api/v1/admin/accounting/tax/suppliers"), financeA, Map.of("name", "Corner Shop", "vatRegistered", false)));
        UUID vatSupplier = id(call(post("/api/v1/admin/accounting/tax/suppliers"), financeA,
                Map.of("name", "Cloud Hosting Pvt Ltd", "pan", pan, "vatRegistered", true, "address", "Baneshwor")));
        call(post("/api/v1/admin/accounting/tax/suppliers"), financeA, Map.of("name", "Same PAN", "pan", pan, "vatRegistered", true))
                .andExpect(jsonPath("$.code").value("SUPPLIER_PAN_TAKEN"));

        call(post("/api/v1/admin/accounting/tax/bills"), financeA, bill(plain, "CS-1", "5290", "100.00", "13.00", null))
                .andExpect(jsonPath("$.code").value("INPUT_VAT_NOT_ALLOWED"));
        call(post("/api/v1/admin/accounting/tax/bills"), financeA, bill(vatSupplier, "X-1", "2110", "100.00", "13.00", null))
                .andExpect(jsonPath("$.code").value("EXPENSE_ACCOUNT_INVALID"));
        String billNo = "INV-" + suffix;
        UUID bill = id(call(post("/api/v1/admin/accounting/tax/bills"), financeA, bill(vatSupplier, billNo, "5230", "10000.00", "1300.00", "SERVICE_VAT")));
        call(post("/api/v1/admin/accounting/tax/bills"), financeA, bill(vatSupplier, billNo, "5230", "10000.00", "1300.00", "SERVICE_VAT"))
                .andExpect(jsonPath("$.code").value("BILL_NUMBER_TAKEN"));

        Map<String, Object> pay = Map.of("paymentAccount", "1120", "paidOn", today.toString(), "reference", "CHQ-" + suffix);
        call(post("/api/v1/admin/accounting/tax/bills/" + bill + "/pay"), financeA, pay).andExpect(jsonPath("$.code").value("SAME_PERSON"));
        call(post("/api/v1/admin/accounting/tax/bills/" + bill + "/pay"), financeB, pay).andExpect(status().isOk());
        call(post("/api/v1/admin/accounting/tax/bills/" + bill + "/pay"), financeB, pay).andExpect(jsonPath("$.code").value("BILL_ALREADY_PAID"));

        JsonNode book = data(call(get("/api/v1/admin/accounting/tax/purchase-book?from=" + today + "&to=" + today), financeA, null));
        JsonNode row = book.valueStream().filter(b -> bill.toString().equals(b.get("id").asString())).findFirst().orElseThrow();
        assertThat(new BigDecimal(row.get("tdsAmount").asString())).isEqualByComparingTo("150.00"); // 1.5% of 10,000
        assertThat(row.get("paidBy").isNull()).isFalse();

        // This month's return: output VAT less input VAT; the month's TDS is deposited all at once.
        String period = currentPeriod();
        JsonNode ret = data(call(get("/api/v1/admin/accounting/tax/periods/" + period + "/return"), financeA, null));
        assertThat(new BigDecimal(ret.get("payable").asString())).isEqualByComparingTo(
                new BigDecimal(ret.get("outputVat").asString()).subtract(new BigDecimal(ret.get("inputVat").asString())));
        assertThat(new BigDecimal(ret.get("inputVat").asString())).isGreaterThanOrEqualTo(new BigDecimal("1300.00"));
        BigDecimal tdsDue = new BigDecimal(ret.get("tdsWithheld").asString());
        assertThat(tdsDue).isGreaterThanOrEqualTo(new BigDecimal("150.00"));
        String challan = "TDS-" + suffix;
        call(post("/api/v1/admin/accounting/tax/deposits"), financeA, deposit("TDS", period, tdsDue.add(BigDecimal.ONE), challan))
                .andExpect(jsonPath("$.code").value("DEPOSIT_EXCEEDS_DUE"));
        call(post("/api/v1/admin/accounting/tax/deposits"), financeA, deposit("TDS", period, tdsDue, challan)).andExpect(status().isCreated());
        JsonNode after = data(call(get("/api/v1/admin/accounting/tax/periods/" + period + "/return"), financeA, null));
        assertThat(new BigDecimal(after.get("tdsWithheld").asString())).isEqualByComparingTo("0.00");
        assertThat(new BigDecimal(after.get("tdsDeposited").asString())).isGreaterThanOrEqualTo(tdsDue);
        call(post("/api/v1/admin/accounting/tax/deposits"), financeA, deposit("TDS", period, tdsDue, challan))
                .andExpect(jsonPath("$.code").value("NOTHING_TO_DEPOSIT"));
    }

    private Map<String, Object> bill(UUID supplier, String no, String account, String taxable, String vat, String rule) {
        var m = new java.util.HashMap<String, Object>(Map.of("supplierId", supplier, "billNumber", no, "billDate", today.toString(),
                "expenseAccount", account, "description", "Servers", "taxableAmount", taxable, "vatAmount", vat));
        if (rule != null) {
            m.put("tdsRule", rule);
        }
        return m;
    }

    private Map<String, Object> deposit(String kind, String period, BigDecimal amount, String challan) {
        return Map.of("kind", kind, "periodId", period, "amount", amount.toPlainString(), "challan", challan, "depositedOn", today.toString(),
                "bankAccount", "1120");
    }

    private String currentPeriod() throws Exception {
        for (JsonNode p : data(call(get("/api/v1/admin/accounting/periods"), financeA, null))) {
            if (!LocalDate.parse(p.get("startsOn").asString()).isAfter(today) && !LocalDate.parse(p.get("endsOn").asString()).isBefore(today)) {
                return p.get("id").asString();
            }
        }
        throw new AssertionError("no current period");
    }

    private String salesBook() {
        return "/api/v1/admin/accounting/tax/sales-book?from=" + today.minusDays(1) + "&to=" + today.plusDays(1);
    }

    private JsonNode invoiceTo(UUID buyer) throws Exception {
        return data(call(get(salesBook()), financeA, null)).valueStream().filter(i -> buyer.toString().equals(i.get("buyerId").asString())
                && !"CREDIT_NOTE".equals(i.get("kind").asString())).findFirst().orElseThrow();
    }

    private JsonNode tdsFor(UUID payee) throws Exception {
        return data(call(get("/api/v1/admin/accounting/tax/tds-register?from=" + today + "&to=" + today), financeA, null)).valueStream()
                .filter(t -> payee.toString().equals(t.get("payeeId").asString())).findFirst().orElseThrow();
    }

    private BigDecimal storeBalance(UUID vendor) throws Exception {
        JsonNode stores = data(call(get("/api/v1/admin/accounting/reports/store-balances?asOf=" + today.plusDays(40)), financeA, null));
        return stores.valueStream().filter(b -> vendor.toString().equals(b.get("partyId").asString())).findFirst()
                .map(b -> new BigDecimal(b.get("balance").asString())).orElse(BigDecimal.ZERO);
    }

    private UUID id(ResultActions result) throws Exception {
        return UUID.fromString(data(result.andExpect(status().isCreated())).get("id").asString());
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
