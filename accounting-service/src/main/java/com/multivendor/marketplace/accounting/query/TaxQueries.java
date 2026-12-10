package com.multivendor.marketplace.accounting.query;

import com.multivendor.marketplace.accounting.invoice.AmountInWords;
import com.multivendor.marketplace.accounting.calendar.BsCalendar;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** IRD books: the Sales Book (invoices and credit notes), Purchase Book, TDS register; and documents to print. */
@Service
@Transactional(readOnly = true)
public class TaxQueries {

    private final JdbcClient jdbc;

    public TaxQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record InvoiceRow(UUID id, String kind, String number, String fiscalYear, LocalDate issueDate, String buyerType, UUID buyerId,
                             String buyerName, String buyerPan, BigDecimal taxableAmount, BigDecimal vatAmount, BigDecimal total,
                             String status, int printCount, String cbmsStatus, UUID originalInvoiceId, String originalNumber) {
    }

    private static final String INVOICE = """
            select i.id, i.kind, i.number, i.fiscal_year, i.issue_date, i.buyer_type, i.buyer_id, i.buyer_name, i.buyer_pan,
                   i.taxable_amount, i.vat_amount, i.total, i.status, i.print_count, i.cbms_status, i.original_invoice_id,
                   o.number as original_number
            from invoices i left join invoices o on o.id = i.original_invoice_id""";

    /** The Sales Book (Sales Register) for a date range: every invoice and credit note in number order. */
    public List<InvoiceRow> salesBook(LocalDate from, LocalDate to, String buyerType) {
        return jdbc.sql(INVOICE + "\nwhere i.issue_date between :f and :t and (cast(:b as varchar) is null or i.buyer_type = :b)"
                        + "\norder by i.issue_date, i.number limit 5000")
                .param("f", from).param("t", to).param("b", buyerType).query(InvoiceRow.class).list();
    }

    public record InvoiceLine(int lineNo, String description, BigDecimal quantity, BigDecimal rate, BigDecimal amount) {
    }

    /**
     * An invoice as printed: the seller's details from tax settings, BS and AD dates, amount in words, and the copy
     * mark ("Copy of original — N") on every print after the first.
     */
    public record PrintableInvoice(InvoiceRow invoice, String sellerName, String sellerAddress, String sellerPan, String issueDateBs,
                                   String buyerAddress, String paymentMethod, String reason, Instant issuedAt, String enteredBy,
                                   List<InvoiceLine> lines, String amountInWords, String copyLabel) {
    }

    public Optional<PrintableInvoice> invoice(UUID id) {
        return jdbc.sql(INVOICE + "\nwhere i.id = :id").param("id", id).query(InvoiceRow.class).optional().map(row -> {
            var extra = jdbc.sql("select buyer_address, payment_method, reason, issued_at, entered_by from invoices where id = :id")
                    .param("id", id).query().singleRow();
            var seller = jdbc.sql("select business_name, business_address, pan from tax_settings").query().singleRow();
            var lines = jdbc.sql("select line_no, description, quantity, rate, amount from invoice_lines where invoice_id = :id order by line_no")
                    .param("id", id).query(InvoiceLine.class).list();
            var bs = BsCalendar.toBs(row.issueDate());
            return new PrintableInvoice(row, (String) seller.get("business_name"), (String) seller.get("business_address"),
                    (String) seller.get("pan"), "%d-%02d-%02d".formatted(bs.year(), bs.month(), bs.day()), (String) extra.get("buyer_address"),
                    (String) extra.get("payment_method"), (String) extra.get("reason"),
                    ((java.sql.Timestamp) extra.get("issued_at")).toInstant(), (String) extra.get("entered_by"), lines,
                    AmountInWords.of(row.total()), row.printCount() == 0 ? null : "Copy of original — " + row.printCount());
        });
    }

    public record BillRow(UUID id, UUID supplierId, String supplierName, String supplierPan, String supplierBillNo, LocalDate billDate,
                          String expenseAccount, String description, BigDecimal taxableAmount, BigDecimal vatAmount, BigDecimal total,
                          String tdsRule, String status, String recordedBy, String paidBy, LocalDate paidOn, BigDecimal tdsAmount) {
    }

    /** The Purchase Book for a date range. */
    public List<BillRow> purchaseBook(LocalDate from, LocalDate to) {
        return jdbc.sql("""
                        select b.id, b.supplier_id, s.name as supplier_name, s.pan as supplier_pan, b.supplier_bill_no, b.bill_date,
                               b.expense_account, b.description, b.taxable_amount, b.vat_amount, b.total, b.tds_rule, b.status, b.recorded_by,
                               b.paid_by, b.paid_on, b.tds_amount
                        from bills b join suppliers s on s.id = b.supplier_id
                        where b.bill_date between :f and :t order by b.bill_date, s.name limit 5000""")
                .param("f", from).param("t", to).query(BillRow.class).list();
    }

    public record Supplier(UUID id, String name, String pan, boolean vatRegistered, String address) {
    }

    public List<Supplier> suppliers() {
        return jdbc.sql("select id, name, pan, vat_registered, address from suppliers order by name").query(Supplier.class).list();
    }

    public record TdsRule(String code, String description, String section, int rateBps, boolean active) {
    }

    public List<TdsRule> tdsRules() {
        return jdbc.sql("select code, description, section, rate_bps, active from tds_rules order by code").query(TdsRule.class).list();
    }

    public record TdsRow(UUID id, String payeeType, UUID payeeId, String payeeName, String payeePan, String rule, int rateBps,
                         BigDecimal gross, BigDecimal tds, LocalDate deductedOn, String status, UUID depositId) {
    }

    /** The TDS register for the e-TDS return. */
    public List<TdsRow> tdsRegister(LocalDate from, LocalDate to) {
        return jdbc.sql("""
                        select id, payee_type, payee_id, payee_name, payee_pan, rule, rate_bps, gross, tds, deducted_on, status, deposit_id
                        from tds_entries where deducted_on between :f and :t order by deducted_on, payee_name limit 5000""")
                .param("f", from).param("t", to).query(TdsRow.class).list();
    }

    public record Deposit(UUID id, String kind, UUID periodId, BigDecimal amount, String challan, LocalDate depositedOn, String recordedBy) {
    }

    public List<Deposit> deposits() {
        return jdbc.sql("select id, kind, period_id, amount, challan, deposited_on, recorded_by from tax_deposits order by deposited_on desc")
                .query(Deposit.class).list();
    }
}
