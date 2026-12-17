package com.multivendor.marketplace.accounting.posting;

import com.multivendor.marketplace.accounting.calendar.BsCalendar;
import com.multivendor.marketplace.accounting.ledger.Journal;
import com.multivendor.marketplace.accounting.ledger.Journal.Entry;
import com.multivendor.marketplace.accounting.ledger.Journal.Line;
import com.multivendor.marketplace.accounting.tax.TaxSettings;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.multivendor.marketplace.accounting.ledger.Accounts.*;

/**
 * The automatic entries for money facts from order-service and payment-service (agent model: the stores' goods are
 * not the marketplace's sales; docs/architecture/finance-and-accounting.md). Each is posted once per source.
 */
@Component
public class SalesPostings {

    private final Journal journal;
    private final TaxSettings tax;
    private final JdbcClient jdbc;

    public SalesPostings(Journal journal, TaxSettings tax, JdbcClient jdbc) {
        this.journal = journal;
        this.tax = tax;
        this.jdbc = jdbc;
    }

    public record SoldLine(BigDecimal lineTotal, BigDecimal discountShare, BigDecimal netAmount, BigDecimal commission) {
    }

    /**
     * A store's part was delivered: what the customer paid for it leaves their advance; the store is owed the price
     * less commission; the marketplace earns the commission and bears its coupon share (guide 13.3).
     */
    public void delivered(UUID vendorOrderId, String vendorOrderNumber, UUID vendorId, String vendorName, UUID customerOrderId,
                          String customerOrderNumber, Instant deliveredAt, List<SoldLine> lines) {
        BigDecimal goods = sum(lines.stream().map(SoldLine::lineTotal).toList());
        BigDecimal discount = sum(lines.stream().map(SoldLine::discountShare).toList());
        BigDecimal paid = sum(lines.stream().map(SoldLine::netAmount).toList());
        BigDecimal commission = sum(lines.stream().map(SoldLine::commission).toList());
        journal.post(Entry.auto(BsCalendar.nepalDate(deliveredAt), "order.vendor-order-delivered", vendorOrderId, vendorOrderNumber,
                "Delivered " + vendorOrderNumber + " for " + vendorName, List.of(
                        Line.debit(CUSTOMER_ADVANCES, paid).party(CUSTOMER, customerOrderId, customerOrderNumber),
                        Line.debit(PROMOTION_EXPENSE, discount).memo("Discount paid by the marketplace"),
                        Line.credit(STORE_PAYABLES, goods.subtract(commission)).party(VENDOR, vendorId, vendorName),
                        Line.credit(COMMISSION_INCOME, commission))));
    }

    /**
     * The order's delivery charge is earned at its first delivery, once per order. It is VAT-inclusive when the
     * marketplace is VAT-registered.
     */
    /** @return the VAT inside the charge (zero when not VAT-registered or no charge) */
    public BigDecimal deliveryCharge(UUID customerOrderId, String customerOrderNumber, BigDecimal charge, Instant deliveredAt) {
        if (charge == null || charge.signum() <= 0) {
            return BigDecimal.ZERO.setScale(2);
        }
        BigDecimal vat = tax.current().vatIn(charge);
        journal.post(Entry.auto(BsCalendar.nepalDate(deliveredAt), "order.delivery-charge", customerOrderId, customerOrderNumber,
                "Delivery charge of " + customerOrderNumber, List.of(
                        Line.debit(CUSTOMER_ADVANCES, charge).party(CUSTOMER, customerOrderId, customerOrderNumber),
                        Line.credit(DELIVERY_INCOME, charge.subtract(vat)),
                        Line.credit(VAT_PAYABLE, vat).memo("Output VAT on delivery"))));
        return vat;
    }

    /**
     * Returned units arrived: the sale is reversed for them. The customer is owed what they paid, the store gives back
     * its earning, the marketplace its commission, and the coupon share is no longer a cost (guide 13.3 event 5).
     */
    public void returned(UUID returnId, UUID vendorId, String vendorOrderNumber, UUID customerOrderId, String customerOrderNumber,
                         BigDecimal goods, BigDecimal refund, BigDecimal commission, Instant receivedAt) {
        journal.post(Entry.auto(BsCalendar.nepalDate(receivedAt), "order.return-received", returnId, vendorOrderNumber,
                "Return received on " + vendorOrderNumber, List.of(
                        Line.debit(STORE_PAYABLES, goods.subtract(commission)).party(VENDOR, vendorId, vendorName(vendorId)),
                        Line.debit(COMMISSION_INCOME, commission).memo("Commission reversed"),
                        Line.credit(CUSTOMER_ADVANCES, refund).party(CUSTOMER, customerOrderId, customerOrderNumber).memo("Refund due"),
                        Line.credit(PROMOTION_EXPENSE, goods.subtract(refund)).memo("Coupon share reversed"))));
    }

    /** Money came in for an order through a wallet, the bank or a rider: held for the customer until delivery. */
    public void received(UUID receiptId, UUID orderId, String orderNumber, String channel, BigDecimal amount, String reference, Instant at) {
        journal.post(Entry.auto(BsCalendar.nepalDate(at), "payment.received", receiptId, reference,
                "Payment for " + orderNumber + " by " + channel, List.of(
                        Line.debit(channelAccount(channel), amount),
                        Line.credit(CUSTOMER_ADVANCES, amount).party(CUSTOMER, orderId, orderNumber))));
    }

    public void refunded(UUID refundId, UUID orderId, String orderNumber, String channel, BigDecimal amount, String reference, Instant at) {
        journal.post(Entry.auto(BsCalendar.nepalDate(at), "payment.refunded", refundId, reference,
                "Refund for " + orderNumber + " by " + channel, List.of(
                        Line.debit(CUSTOMER_ADVANCES, amount).party(CUSTOMER, orderId, orderNumber),
                        Line.credit(channelAccount(channel), amount))));
    }

    /** The account a channel lands in (Accounting → Settings), e.g. ESEWA → 1130 eSewa wallet. */
    public String channelAccount(String channel) {
        return jdbc.sql("select a.code from channel_accounts c join accounts a on a.id = c.account_id where c.channel = :c")
                .param("c", channel).query(String.class).optional().orElse(BANK);
    }

    private String vendorName(UUID vendorId) {
        return jdbc.sql("""
                        select l.party_name from journal_lines l where l.party_type = 'VENDOR' and l.party_id = :v and l.party_name is not null
                        limit 1""").param("v", vendorId).query(String.class).optional().orElse(null);
    }

    private static BigDecimal sum(List<BigDecimal> values) {
        List<BigDecimal> list = new ArrayList<>(values);
        return list.stream().reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
    }
}
