package com.multivendor.marketplace.accounting.posting;

import com.multivendor.marketplace.accounting.calendar.BsCalendar;
import com.multivendor.marketplace.accounting.ledger.Journal;
import com.multivendor.marketplace.accounting.ledger.Journal.Entry;
import com.multivendor.marketplace.accounting.ledger.Journal.Line;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static com.multivendor.marketplace.accounting.ledger.Accounts.*;

/** Entries for finance-service's settlement events. Each is posted once per source. */
@Component
public class SettlementPostings {

    private final Journal journal;
    private final SalesPostings sales;

    public SettlementPostings(Journal journal, SalesPostings sales) {
        this.journal = journal;
        this.sales = sales;
    }

    /** VAT on the statement's commission is charged to the store: it leaves its payable for VAT payable (negative: a credit). */
    public void statementApproved(UUID statementId, String settlementNumber, UUID vendorId, String vendorName, BigDecimal vat, Instant at) {
        if (vat.signum() == 0) {
            return;
        }
        BigDecimal amount = vat.abs();
        boolean charge = vat.signum() > 0;
        journal.post(Entry.auto(BsCalendar.nepalDate(at), "finance.statement-approved", statementId, settlementNumber,
                (charge ? "VAT on commission charged to " : "VAT on commission credited to ") + vendorName, List.of(
                        (charge ? Line.debit(STORE_PAYABLES, amount) : Line.credit(STORE_PAYABLES, amount)).party(VENDOR, vendorId, vendorName),
                        charge ? Line.credit(VAT_PAYABLE, amount) : Line.debit(VAT_PAYABLE, amount))));
    }

    /** A store was paid: its payable falls by the gross; the bank or wallet by the net; TDS is owed to IRD. */
    public void payoutRecorded(UUID payoutId, UUID vendorId, String vendorName, String vendorPan, BigDecimal gross, BigDecimal tds,
                               BigDecimal net, String method, String reference, LocalDate paidOn) {
        journal.post(Entry.auto(paidOn, "finance.payout-recorded", payoutId, reference, "Payout to " + vendorName, List.of(
                Line.debit(STORE_PAYABLES, gross).party(VENDOR, vendorId, vendorName),
                Line.credit(sales.channelAccount(payoutChannel(method)), net),
                Line.credit(TDS_PAYABLE, tds).memo("TDS withheld" + (vendorPan == null ? "" : ", PAN " + vendorPan)))));
    }

    /** The payout bounced: the money is back and the store is owed it again. */
    public void payoutFailed(UUID payoutId, UUID vendorId, String vendorName, BigDecimal gross, BigDecimal tds, BigDecimal net, String method,
                             String reason, Instant at) {
        journal.post(Entry.auto(BsCalendar.nepalDate(at), "finance.payout-failed", payoutId, null, "Failed payout to " + vendorName + ": " + reason,
                List.of(Line.debit(sales.channelAccount(payoutChannel(method)), net),
                        Line.debit(TDS_PAYABLE, tds).memo("TDS no longer withheld"),
                        Line.credit(STORE_PAYABLES, gross).party(VENDOR, vendorId, vendorName))));
    }

    /** A penalty earns other income; a correction in the store's favour is an expense. */
    /** Sponsored-listing fees charged to stores (VAT on them is booked with the statement, like commission VAT). */
    static final String ADVERTISING_INCOME = "4130";

    public void adjustment(UUID adjustmentId, UUID vendorId, String vendorName, String kind, BigDecimal earning, String description, Instant at) {
        BigDecimal amount = earning.abs();
        List<Line> lines = earning.signum() < 0
                ? List.of(Line.debit(STORE_PAYABLES, amount).party(VENDOR, vendorId, vendorName),
                        Line.credit("ADVERTISING".equals(kind) ? ADVERTISING_INCOME : "4190", amount))
                : List.of(Line.debit("5290", amount), Line.credit(STORE_PAYABLES, amount).party(VENDOR, vendorId, vendorName));
        journal.post(Entry.auto(BsCalendar.nepalDate(at), "finance.adjustment-recorded", adjustmentId, kind, description, lines));
    }

    /** Bank transfers go out of the payout bank account; wallet payouts out of that wallet. */
    static String payoutChannel(String method) {
        return method == null || "BANK_TRANSFER".equals(method) ? "PAYOUT" : method;
    }
}
