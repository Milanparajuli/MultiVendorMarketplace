package com.multivendor.marketplace.accounting.web;

import com.multivendor.marketplace.accounting.ledger.Accounts;
import com.multivendor.marketplace.accounting.query.Reports;
import com.multivendor.marketplace.accounting.tax.TaxSettings;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/** What finance-service needs from the books: the VAT status to charge, and the store payables to reconcile with. */
@RestController
@RequestMapping("/internal/v1/accounting")
@PreAuthorize("hasAuthority('SCOPE_accounting.read')")
public class InternalAccountingController {

    /** Late auto entries can be dated into a later open month, so reconciliation counts every posting. */
    private static final LocalDate ALL = LocalDate.of(9999, 12, 31);

    private final TaxSettings tax;
    private final Reports reports;

    public InternalAccountingController(TaxSettings tax, Reports reports) {
        this.tax = tax;
        this.reports = reports;
    }

    public record TaxProfile(boolean vatRegistered, int vatRateBps) {
    }

    /** Whether the marketplace charges VAT on its commission, and at what rate. Services with accounting.read. */
    @GetMapping("/tax-profile")
    public ApiResponse<TaxProfile> taxProfile() {
        var s = tax.current();
        return ApiResponse.ok(new TaxProfile(s.vatRegistered(), s.vatRateBps()), "Tax profile loaded.");
    }

    /** What the books say each store is owed (negative: owes back), counting every posting. Services with accounting.read. */
    @GetMapping("/store-balances")
    public ApiResponse<List<Reports.PartyBalance>> storeBalances() {
        return ApiResponse.ok(reports.partyBalances(Accounts.STORE_PAYABLES, ALL), "Store balances listed.");
    }
}
