package com.multivendor.marketplace.accounting.web;

import com.multivendor.marketplace.accounting.ledger.Accounts;
import com.multivendor.marketplace.accounting.query.Reports;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Financial statements and ledgers (docs/working.txt ch. 13-14). Dates are Nepal dates; ranges at most about a year. */
@RestController
@RequestMapping("/api/v1/admin/accounting/reports")
@PreAuthorize("hasAnyRole('ADMIN', 'FINANCE')")
@Validated
public class AccountingReportController {

    private final Reports reports;

    public AccountingReportController(Reports reports) {
        this.reports = reports;
    }

    /** Opening balance, debits, credits and closing balance of every account (debit-positive). Administrators and finance. */
    @GetMapping("/trial-balance")
    public ApiResponse<List<Reports.TrialBalanceRow>> trialBalance(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                                   @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(reports.trialBalance(from, to), "Trial balance prepared.");
    }

    /** One account's lines with a running balance, optionally for one store, order or supplier. Administrators and finance. */
    @GetMapping("/ledger")
    public ApiResponse<Reports.Ledger> ledger(@RequestParam @Pattern(regexp = "^[0-9]{4,10}$") String account,
                                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                              @RequestParam(required = false) UUID partyId,
                                              @RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page,
                                              @RequestParam(defaultValue = "100") @Min(1) @Max(500) int size) {
        return ApiResponse.ok(reports.ledger(account, from, to, partyId, page, size), "Ledger prepared.");
    }

    /** Income and expenses for the range and the net profit or loss. Administrators and finance. */
    @GetMapping("/profit-and-loss")
    public ApiResponse<Reports.ProfitAndLoss> profitAndLoss(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(reports.profitAndLoss(from, to), "Profit and loss prepared.");
    }

    /** Assets, liabilities and equity at the end of a day. Administrators and finance. */
    @GetMapping("/balance-sheet")
    public ApiResponse<Reports.BalanceSheet> balanceSheet(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return ApiResponse.ok(reports.balanceSheet(asOf), "Balance sheet prepared.");
    }

    /** Money in and out of cash, bank and wallet accounts, by cause. Administrators and finance. */
    @GetMapping("/cash-flow")
    public ApiResponse<Reports.CashFlow> cashFlow(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                  @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(reports.cashFlow(from, to), "Cash flow prepared.");
    }

    /** How much of the cash is the marketplace's own, after what it holds for stores, customers and taxes. Administrators and finance. */
    @GetMapping("/funds")
    public ApiResponse<Reports.Funds> funds(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return ApiResponse.ok(reports.funds(asOf), "Funds prepared.");
    }

    /** What each store is owed (positive) or owes back (negative) in the books at the end of a day. Administrators and finance. */
    @GetMapping("/store-balances")
    public ApiResponse<List<Reports.PartyBalance>> storeBalances(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return ApiResponse.ok(reports.partyBalances(Accounts.STORE_PAYABLES, asOf), "Store balances listed.");
    }
}
