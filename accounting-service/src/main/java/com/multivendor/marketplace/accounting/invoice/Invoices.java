package com.multivendor.marketplace.accounting.invoice;

import com.multivendor.marketplace.accounting.AccountingErrorCode;
import com.multivendor.marketplace.accounting.calendar.BsCalendar;
import com.multivendor.marketplace.accounting.calendar.FiscalCalendar;
import com.multivendor.marketplace.accounting.ledger.DocumentNumbers;
import com.multivendor.marketplace.accounting.ledger.Journal;
import com.multivendor.marketplace.accounting.ledger.Journal.Entry;
import com.multivendor.marketplace.accounting.ledger.Journal.Line;
import com.multivendor.marketplace.accounting.tax.TaxSettings;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.multivendor.marketplace.accounting.ledger.Accounts.*;

/**
 * The marketplace's own invoices (agent model): commission to stores, delivery to customers. A VAT-registered
 * marketplace issues tax invoices, otherwise plain (PAN) invoices. Numbers are gap-free per fiscal year; corrections
 * are credit notes that point at the original, never edits or deletions (IRD rules).
 */
@Component
public class Invoices {

    private final JdbcClient jdbc;
    private final TaxSettings tax;
    private final FiscalCalendar calendar;
    private final DocumentNumbers numbers;
    private final Journal journal;
    private final AuditTrail audit;
    private final Clock clock;
    private final TransactionTemplate tx;

    public Invoices(JdbcClient jdbc, TaxSettings tax, FiscalCalendar calendar, DocumentNumbers numbers, Journal journal, AuditTrail audit,
                    Clock clock, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.tax = tax;
        this.calendar = calendar;
        this.numbers = numbers;
        this.journal = journal;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    public record Buyer(String type, UUID id, String name, String pan, String address) {
    }

    public record InvoiceLine(String description, BigDecimal quantity, BigDecimal rate, BigDecimal amount) {
    }

    /**
     * The commission invoice of a settlement statement (or a credit note, when returns made the commission negative),
     * issued when the statement is approved.
     */
    public void commission(UUID statementId, String settlementNumber, UUID vendorId, String vendorName, String pan, String address,
                           BigDecimal commission, BigDecimal vat, Instant at) {
        if (commission.signum() == 0 && vat.signum() == 0) {
            return;
        }
        Buyer buyer = new Buyer(VENDOR, vendorId, vendorName, pan, address);
        String description = "Marketplace commission and fees, settlement " + settlementNumber;
        if (commission.signum() > 0) {
            issue(null, buyer, "finance.statement-approved", statementId.toString(), List.of(line(description, commission)), commission,
                    vat, null, null, "system", at);
            return;
        }
        UUID original = jdbc.sql("""
                        select id from invoices where buyer_type = 'VENDOR' and buyer_id = :v and kind <> 'CREDIT_NOTE' and status = 'ACTIVE'
                        order by issued_at desc limit 1""").param("v", vendorId).query(UUID.class).optional().orElse(null);
        if (original != null) {
            issue(original, buyer, "finance.statement-approved", statementId.toString(), List.of(line(description + " (returns)", commission.abs())),
                    commission.abs(), vat.abs(), null, "Commission reversed on returned goods", "system", at);
        }
    }

    /** The delivery charge's invoice to the customer, issued at the order's first delivery (VAT-inclusive charge). */
    public void delivery(UUID customerOrderId, String orderNumber, String buyerName, String buyerAddress, String paymentMethod,
                         BigDecimal charge, BigDecimal vat, Instant at) {
        if (charge == null || charge.signum() <= 0) {
            return;
        }
        BigDecimal taxable = charge.subtract(vat);
        issue(null, new Buyer(CUSTOMER, customerOrderId, buyerName == null || buyerName.isBlank() ? "Customer" : buyerName, null, buyerAddress),
                "order.delivery-charge", customerOrderId.toString(), List.of(line("Delivery of order " + orderNumber, taxable)), taxable, vat,
                paymentMethod, null, "system", at);
    }

    /**
     * Credits part or all of a delivery invoice (e.g. delivery refunded): delivery income and VAT go down and the
     * customer is owed the amount, which payment-service refunds. Commission is corrected through finance adjustments.
     */
    public UUID creditDelivery(UUID invoiceId, BigDecimal taxable, String reason) {
        String actor = CurrentUser.require().id().toString();
        return tx.execute(s -> {
            var inv = jdbc.sql("""
                            select kind, buyer_type, buyer_id, buyer_name, buyer_pan, buyer_address, number, taxable_amount, vat_amount, status
                            from invoices where id = :id for update""").param("id", invoiceId).query().listOfRows().stream().findFirst()
                    .orElseThrow(() -> new BusinessException(AccountingErrorCode.INVOICE_NOT_FOUND));
            if ("CREDIT_NOTE".equals(inv.get("kind")) || !"ACTIVE".equals(inv.get("status")) || !CUSTOMER.equals(inv.get("buyer_type"))) {
                throw new BusinessException(AccountingErrorCode.NOT_CREDITABLE);
            }
            BigDecimal originalTaxable = (BigDecimal) inv.get("taxable_amount");
            BigDecimal credited = jdbc.sql("select coalesce(sum(taxable_amount), 0) from invoices where original_invoice_id = :id")
                    .param("id", invoiceId).query(BigDecimal.class).single();
            if (taxable.add(credited).compareTo(originalTaxable) > 0) {
                throw new BusinessException(AccountingErrorCode.CREDIT_EXCEEDS_INVOICE);
            }
            BigDecimal vat = ((BigDecimal) inv.get("vat_amount")).multiply(taxable).divide(originalTaxable, 2, RoundingMode.HALF_UP);
            Instant now = clock.instant();
            UUID orderId = (UUID) inv.get("buyer_id");
            UUID noteId = issue(invoiceId, new Buyer(CUSTOMER, orderId, (String) inv.get("buyer_name"), (String) inv.get("buyer_pan"),
                            (String) inv.get("buyer_address")), "credit-note", UuidV7.generate().toString(),
                    List.of(line("Credit on " + inv.get("number") + ": " + reason, taxable)), taxable, vat, null, reason, actor, now);
            String number = jdbc.sql("select number from invoices where id = :id").param("id", noteId).query(String.class).single();
            journal.post(Entry.auto(BsCalendar.nepalDate(now), "invoice.credit-note", noteId, number, "Credit note " + number + ": " + reason, List.of(
                    Line.debit(DELIVERY_INCOME, taxable), Line.debit(VAT_PAYABLE, vat).memo("Output VAT reversed"),
                    Line.credit(CUSTOMER_ADVANCES, taxable.add(vat)).party(CUSTOMER, orderId, (String) inv.get("number")).memo("Refund due"))));
            audit.record("CREDIT_NOTE_ISSUED", "INVOICE", noteId, Map.of("original", invoiceId, "taxable", taxable, "reason", reason));
            return noteId;
        });
    }

    /** Counts a print: the first is the original, later ones are marked as copies (IRD). Returns the new count. */
    public int printed(UUID invoiceId) {
        String actor = CurrentUser.require().id().toString();
        return tx.execute(s -> {
            Integer count = jdbc.sql("""
                            update invoices set print_count = print_count + 1, last_printed_at = :now, last_printed_by = :actor, updated_at = :now,
                                version = version + 1 where id = :id returning print_count""")
                    .param("now", Timestamp.from(clock.instant())).param("actor", actor).param("id", invoiceId).query(Integer.class).optional()
                    .orElseThrow(() -> new BusinessException(AccountingErrorCode.INVOICE_NOT_FOUND));
            audit.record("INVOICE_PRINTED", "INVOICE", invoiceId, Map.of("copy", count));
            return count;
        });
    }

    /** Issues once per source: a repeated event returns the invoice already issued. Call inside a transaction. */
    UUID issue(UUID originalId, Buyer buyer, String sourceType, String sourceId, List<InvoiceLine> lines, BigDecimal taxable, BigDecimal vat,
               String paymentMethod, String reason, String enteredBy, Instant at) {
        var existing = jdbc.sql("select id from invoices where source_type = :t and source_id = :s").param("t", sourceType).param("s", sourceId)
                .query(UUID.class).optional();
        if (existing.isPresent()) {
            return existing.get();
        }
        TaxSettings.Settings settings = tax.current();
        LocalDate date = BsCalendar.nepalDate(at);
        String fiscalYear = BsCalendar.fiscalLabel(BsCalendar.toBs(date).fiscalYear());
        String kind = originalId != null ? "CREDIT_NOTE" : settings.vatRegistered() ? "TAX_INVOICE" : "INVOICE";
        String series = "CREDIT_NOTE".equals(kind) ? "CN" : null;
        String number = settings.invoicePrefix() + "-" + (series == null ? "" : series + "-") + fiscalYear + "-"
                + "%06d".formatted(numbers.next(series == null ? "INVOICE" : "CREDIT_NOTE", fiscalYear));
        UUID id = UuidV7.generate();
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.sql("""
                        insert into invoices (id, kind, number, fiscal_year, issue_date, issued_at, buyer_type, buyer_id, buyer_name, buyer_pan,
                                              buyer_address, original_invoice_id, reason, source_type, source_id, taxable_amount, vat_amount, total,
                                              payment_method, status, entered_by, cbms_status, created_at, updated_at)
                        values (:id, :kind, :number, :fy, :date, :issuedAt, :buyerType, :buyerId, :buyerName, :buyerPan, :buyerAddress, :original,
                                :reason, :sourceType, :sourceId, :taxable, :vat, :total, :method, 'ACTIVE', :enteredBy, :cbms, :now, :now)""")
                .param("id", id).param("kind", kind).param("number", number).param("fy", fiscalYear).param("date", date)
                .param("issuedAt", Timestamp.from(at)).param("buyerType", buyer.type()).param("buyerId", buyer.id()).param("buyerName", buyer.name())
                .param("buyerPan", buyer.pan()).param("buyerAddress", buyer.address()).param("original", originalId).param("reason", reason)
                .param("sourceType", sourceType).param("sourceId", sourceId).param("taxable", taxable).param("vat", vat)
                .param("total", taxable.add(vat)).param("method", paymentMethod).param("enteredBy", enteredBy)
                .param("cbms", settings.cbmsEnabled() && settings.vatRegistered() ? "PENDING" : "NOT_REQUIRED").param("now", now).update();
        int no = 1;
        for (InvoiceLine l : lines) {
            jdbc.sql("""
                            insert into invoice_lines (invoice_id, line_no, description, quantity, rate, amount)
                            values (:id, :no, :description, :quantity, :rate, :amount)""")
                    .param("id", id).param("no", no++).param("description", l.description()).param("quantity", l.quantity())
                    .param("rate", l.rate()).param("amount", l.amount()).update();
        }
        calendar.periodFor(date);
        return id;
    }

    private static InvoiceLine line(String description, BigDecimal amount) {
        return new InvoiceLine(description, BigDecimal.ONE, amount, amount);
    }
}
