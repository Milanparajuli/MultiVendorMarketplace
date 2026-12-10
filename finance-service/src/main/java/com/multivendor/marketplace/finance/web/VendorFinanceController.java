package com.multivendor.marketplace.finance.web;

import com.multivendor.marketplace.finance.FinanceErrorCode;
import com.multivendor.marketplace.finance.query.FinanceQueries;
import com.multivendor.marketplace.finance.web.dto.FinanceDtos.EarningPage;
import com.multivendor.marketplace.finance.web.dto.FinanceDtos.StatementDetail;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** A store's own money (guide 12.6): stages, statements and payouts. Store members with VIEW_FINANCE. */
@RestController
@RequestMapping("/api/v1/finance/vendors/{vendorId}")
@Validated
public class VendorFinanceController {

    static final String VIEW_FINANCE = "VIEW_FINANCE";

    private final VendorAccess access;
    private final FinanceQueries queries;

    public VendorFinanceController(VendorAccess access, FinanceQueries queries) {
        this.access = access;
        this.queries = queries;
    }

    /** Pending, on hold, eligible, in settlement and paid amounts, and the balance owed. Store members with VIEW_FINANCE. */
    @GetMapping("/summary")
    public ApiResponse<FinanceQueries.Summary> summary(@PathVariable UUID vendorId) {
        access.require(vendorId, VIEW_FINANCE);
        return ApiResponse.ok(queries.summary(vendorId), "Summary loaded.");
    }

    /** Earnings per order part, newest first, optionally one stage. Store members with VIEW_FINANCE. */
    @GetMapping("/earnings")
    public ApiResponse<EarningPage> earnings(@PathVariable UUID vendorId,
                                             @RequestParam(required = false) @Pattern(regexp = "^(PENDING|DELIVERED|IN_SETTLEMENT|PAID)$") String stage,
                                             @RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page) {
        access.require(vendorId, VIEW_FINANCE);
        var rows = queries.earnings(vendorId, stage, page);
        return ApiResponse.ok(new EarningPage(rows.stream().limit(50).toList(), page, rows.size() > 50), "Earnings listed.");
    }

    /** Approved settlement statements, newest first. Store members with VIEW_FINANCE. */
    @GetMapping("/statements")
    public ApiResponse<List<FinanceQueries.StatementRow>> statements(@PathVariable UUID vendorId) {
        access.require(vendorId, VIEW_FINANCE);
        return ApiResponse.ok(queries.vendorStatements(vendorId), "Statements listed.");
    }

    /** One statement with the orders, adjustments and payouts behind it. Store members with VIEW_FINANCE. */
    @GetMapping("/statements/{statementId}")
    public ApiResponse<StatementDetail> statement(@PathVariable UUID vendorId, @PathVariable UUID statementId) {
        access.require(vendorId, VIEW_FINANCE);
        var st = queries.statement(statementId).filter(s -> s.vendorId().equals(vendorId) && !"DRAFT".equals(s.status())
                        && !"CANCELLED".equals(s.status()))
                .orElseThrow(() -> new BusinessException(FinanceErrorCode.STATEMENT_NOT_FOUND));
        return ApiResponse.ok(new StatementDetail(st, queries.statementEarnings(statementId), queries.statementAdjustments(statementId),
                queries.statementPayouts(statementId)), "Statement loaded.");
    }
}
