package com.multivendor.marketplace.finance.web;

import com.multivendor.marketplace.finance.FinanceErrorCode;
import com.multivendor.marketplace.finance.client.AccountingClient;
import com.multivendor.marketplace.finance.query.FinanceQueries;
import com.multivendor.marketplace.finance.settlement.Settlements;
import com.multivendor.marketplace.finance.web.dto.FinanceDtos.*;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.client.InternalResponses;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Settlement and payouts for marketplace finance staff (guide 12). */
@RestController
@RequestMapping("/api/v1/admin/finance")
@PreAuthorize("hasAnyRole('ADMIN', 'FINANCE')")
@Validated
public class AdminFinanceController {

    private final Settlements settlements;
    private final FinanceQueries queries;
    private final AccountingClient accounting;

    public AdminFinanceController(Settlements settlements, FinanceQueries queries, AccountingClient accounting) {
        this.settlements = settlements;
        this.queries = queries;
        this.accounting = accounting;
    }

    /** Settlements, newest first (50 a page). Administrators and finance. */
    @GetMapping("/settlements")
    public ApiResponse<List<FinanceQueries.SettlementRow>> settlements(@RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page) {
        return ApiResponse.ok(queries.settlements(page).stream().limit(50).toList(), "Settlements listed.");
    }

    /**
     * Prepares a settlement of everything eligible now: delivered, paid, return window over. One at a time; a second
     * person approves it. Administrators and finance.
     */
    @PostMapping("/settlements")
    public ResponseEntity<ApiResponse<IdResponse>> prepare() {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(new IdResponse(settlements.prepare()), "Settlement prepared."));
    }

    /** A settlement with each store's statement. Administrators and finance. */
    @GetMapping("/settlements/{settlementId}")
    public ApiResponse<SettlementDetail> settlement(@PathVariable UUID settlementId) {
        var row = queries.settlement(settlementId).orElseThrow(() -> new BusinessException(FinanceErrorCode.SETTLEMENT_NOT_FOUND));
        return ApiResponse.ok(new SettlementDetail(row, queries.settlementStatements(settlementId)), "Settlement loaded.");
    }

    /** Approves a prepared settlement; never by the person who prepared it. Administrators and finance. */
    @PostMapping("/settlements/{settlementId}/approve")
    public ApiResponse<Void> approve(@PathVariable UUID settlementId) {
        settlements.approve(settlementId);
        return ApiResponse.ok(null, "Settlement approved.");
    }

    /** Cancels a prepared settlement, freeing its earnings for the next one. Administrators and finance. */
    @PostMapping("/settlements/{settlementId}/cancel")
    public ApiResponse<Void> cancel(@PathVariable UUID settlementId) {
        settlements.cancel(settlementId);
        return ApiResponse.ok(null, "Settlement cancelled.");
    }

    /** Statements with money left to pay, or held. Administrators and finance. */
    @GetMapping("/statements")
    public ApiResponse<List<FinanceQueries.StatementRow>> openStatements() {
        return ApiResponse.ok(queries.openStatements(), "Statements listed.");
    }

    /** One statement with its orders, adjustments and payouts. Administrators and finance. */
    @GetMapping("/statements/{statementId}")
    public ApiResponse<StatementDetail> statement(@PathVariable UUID statementId) {
        var st = queries.statement(statementId).orElseThrow(() -> new BusinessException(FinanceErrorCode.STATEMENT_NOT_FOUND));
        return ApiResponse.ok(new StatementDetail(st, queries.statementEarnings(statementId), queries.statementAdjustments(statementId),
                queries.statementPayouts(statementId)), "Statement loaded.");
    }

    /** Holds a statement's payouts with the reason the store sees. Administrators and finance. */
    @PostMapping("/statements/{statementId}/hold")
    public ApiResponse<Void> hold(@PathVariable UUID statementId, @Valid @RequestBody ReasonRequest body) {
        settlements.hold(statementId, body.reason());
        return ApiResponse.ok(null, "Statement held.");
    }

    /** Releases a held statement for payment. Administrators and finance. */
    @PostMapping("/statements/{statementId}/release")
    public ApiResponse<Void> release(@PathVariable UUID statementId, @Valid @RequestBody(required = false) NoteRequest body) {
        settlements.release(statementId, body == null ? null : body.note());
        return ApiResponse.ok(null, "Statement released.");
    }

    /** Records a payout (all or part of what is left), with the bank or wallet reference; TDS is withheld. Administrators and finance. */
    @PostMapping("/statements/{statementId}/payouts")
    public ResponseEntity<ApiResponse<IdResponse>> pay(@PathVariable UUID statementId, @Valid @RequestBody PayoutRequest body) {
        UUID id = settlements.recordPayout(statementId, body.gross(), body.method(), body.reference().strip(), body.paidOn());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(new IdResponse(id), "Payout recorded."));
    }

    /** Marks a payout as failed (e.g. a wrong account): the amount is owed again. Administrators and finance. */
    @PostMapping("/payouts/{payoutId}/failed")
    public ApiResponse<Void> failed(@PathVariable UUID payoutId, @Valid @RequestBody ReasonRequest body) {
        settlements.failPayout(payoutId, body.reason());
        return ApiResponse.ok(null, "Payout marked as failed.");
    }

    /** A penalty (negative) or correction to what a store is owed, settled in its next statement. Administrators and finance. */
    @PostMapping("/adjustments")
    public ResponseEntity<ApiResponse<IdResponse>> adjust(@Valid @RequestBody AdjustmentRequest body) {
        if (body.earning().signum() == 0 || ("PENALTY".equals(body.kind()) && body.earning().signum() > 0)) {
            throw BusinessException.invalidField("earning", "Sign", "must be non-zero, and negative for a penalty");
        }
        UUID id = settlements.adjust(body.vendorId(), queries.vendorName(body.vendorId()).orElse(null), body.kind(), body.earning(),
                body.description());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(new IdResponse(id), "Adjustment recorded."));
    }

    /** A store's money summary, as the store sees it. Administrators and finance. */
    @GetMapping("/vendors/{vendorId}/summary")
    public ApiResponse<FinanceQueries.Summary> vendorSummary(@PathVariable UUID vendorId) {
        return ApiResponse.ok(queries.summary(vendorId), "Summary loaded.");
    }

    /** TDS rates on payouts to stores, newest first. Administrators and finance. */
    @GetMapping("/tds-rates")
    public ApiResponse<List<FinanceQueries.TdsRate>> tdsRates() {
        return ApiResponse.ok(queries.tdsRates(), "TDS rates listed.");
    }

    /** Sets the TDS rate from a date (today or later). Administrators only. */
    @PostMapping("/tds-rates")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Void> setTdsRate(@Valid @RequestBody TdsRateRequest body) {
        settlements.setTdsRate(body.effectiveFrom(), body.rateBps(), body.section());
        return ApiResponse.ok(null, "TDS rate set.");
    }

    /**
     * The golden control (guide 12.7): what finance says each store is owed against the books' store payables. Any
     * difference must be found before the next payout. Administrators and finance.
     */
    @GetMapping("/reconciliation")
    public ApiResponse<Reconciliation> reconciliation() {
        Map<UUID, BigDecimal> finance = queries.balances();
        Map<UUID, BigDecimal> books = new HashMap<>();
        Map<UUID, String> names = new HashMap<>();
        for (var b : InternalResponses.data(accounting.storeBalances())) {
            books.put(b.partyId(), b.balance());
            names.put(b.partyId(), b.partyName());
        }
        Set<UUID> vendors = new HashSet<>(finance.keySet());
        vendors.addAll(books.keySet());
        BigDecimal zero = BigDecimal.ZERO.setScale(2);
        List<ReconciliationRow> differences = vendors.stream().map(v -> {
            BigDecimal f = finance.getOrDefault(v, zero);
            BigDecimal b = books.getOrDefault(v, zero);
            return new ReconciliationRow(v, names.getOrDefault(v, queries.vendorName(v).orElse(null)), f, b, f.subtract(b));
        }).filter(r -> r.difference().signum() != 0).toList();
        BigDecimal financeTotal = finance.values().stream().reduce(zero, BigDecimal::add);
        BigDecimal booksTotal = books.values().stream().reduce(zero, BigDecimal::add);
        return ApiResponse.ok(new Reconciliation(differences.isEmpty(), financeTotal, booksTotal, differences), "Reconciliation done.");
    }
}
