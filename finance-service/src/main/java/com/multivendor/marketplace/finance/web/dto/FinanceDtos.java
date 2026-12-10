package com.multivendor.marketplace.finance.web.dto;

import com.multivendor.marketplace.finance.query.FinanceQueries;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class FinanceDtos {

    private static final String TEXT = "^[^<>]*$";

    private FinanceDtos() {
    }

    /** gross: before TDS; the statement's TDS rate is withheld from it. */
    public record PayoutRequest(@NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal gross,
                                @NotBlank @Pattern(regexp = "^(BANK_TRANSFER|ESEWA|KHALTI)$") String method,
                                @NotBlank @Size(max = 60) @Pattern(regexp = "^[A-Za-z0-9/_.-]+$") String reference,
                                @NotNull LocalDate paidOn) {
    }

    public record ReasonRequest(@NotBlank @Size(max = 300) @Pattern(regexp = TEXT) String reason) {
    }

    public record NoteRequest(@Size(max = 300) @Pattern(regexp = TEXT) String note) {
    }

    /** earning: signed change to what the store is owed; a penalty must be negative. */
    public record AdjustmentRequest(@NotNull UUID vendorId, @NotBlank @Pattern(regexp = "^(PENALTY|CORRECTION)$") String kind,
                                    @NotNull @Digits(integer = 12, fraction = 2) BigDecimal earning,
                                    @NotBlank @Size(max = 300) @Pattern(regexp = TEXT) String description) {
    }

    /** rateBps: 100 = 1%. */
    public record TdsRateRequest(@NotNull LocalDate effectiveFrom, @Min(0) @Max(5000) int rateBps,
                                 @NotBlank @Size(max = 60) @Pattern(regexp = TEXT) String section) {
    }

    public record IdResponse(UUID id) {
    }

    public record EarningPage(List<FinanceQueries.EarningRow> content, int page, boolean more) {
    }

    public record StatementDetail(FinanceQueries.StatementRow statement, List<FinanceQueries.EarningRow> earnings,
                                  List<FinanceQueries.AdjustmentRow> adjustments, List<FinanceQueries.PayoutRow> payouts) {
    }

    public record SettlementDetail(FinanceQueries.SettlementRow settlement, List<FinanceQueries.StatementRow> statements) {
    }

    /** difference = finance − books; anything but zero must be found before the next payout (guide 12.7). */
    public record ReconciliationRow(UUID vendorId, String vendorName, BigDecimal finance, BigDecimal books, BigDecimal difference) {
    }

    public record Reconciliation(boolean matches, BigDecimal financeTotal, BigDecimal booksTotal, List<ReconciliationRow> differences) {
    }
}
