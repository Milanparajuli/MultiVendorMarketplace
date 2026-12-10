package com.multivendor.marketplace.accounting.web.dto;

import com.multivendor.marketplace.accounting.calendar.BsCalendar;
import com.multivendor.marketplace.accounting.invoice.AmountInWords;
import com.multivendor.marketplace.accounting.ledger.Journal;
import com.multivendor.marketplace.accounting.query.JournalQueries;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class AccountingDtos {

    private static final String TEXT = "^[^<>]*$";

    private AccountingDtos() {
    }

    /** A date as printed on Nepali documents, e.g. "2082-04-01" (Shrawan 1, 2082). */
    public static String bs(LocalDate date) {
        return date == null ? null : BsCalendar.toBs(date).toString();
    }

    public record AccountRequest(@NotBlank @Pattern(regexp = "^[0-9]{4,10}$") String code,
                                 @NotBlank @Size(max = 120) @Pattern(regexp = TEXT) String name,
                                 @NotBlank @Pattern(regexp = "^(ASSET|LIABILITY|EQUITY|INCOME|EXPENSE)$") String type,
                                 @Size(max = 300) @Pattern(regexp = TEXT) String description,
                                 @Size(max = 40) @Pattern(regexp = TEXT) String reportGroup, Boolean taxDeductible) {
    }

    /** reportGroup: the profit and loss heading; taxDeductible false for expenses the tax return adds back. */
    public record AccountUpdateRequest(@NotBlank @Size(max = 120) @Pattern(regexp = TEXT) String name,
                                       @Size(max = 300) @Pattern(regexp = TEXT) String description, boolean active,
                                       @Size(max = 40) @Pattern(regexp = TEXT) String reportGroup, Boolean taxDeductible) {
    }

    /** One line of a manual voucher: a debit or a credit, not both. */
    public record VoucherLineRequest(@NotBlank @Pattern(regexp = "^[0-9]{4,10}$") String accountCode,
                                     @NotNull @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) BigDecimal debit,
                                     @NotNull @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) BigDecimal credit,
                                     @Size(max = 300) @Pattern(regexp = TEXT) String memo) {
    }

    /**
     * type: JV journal, PV payment, RV receipt, CV contra; it must match the lines. counterparty: paid to / received
     * from (required for PV and RV); instrumentNo: the cheque or transfer number.
     */
    public record VoucherRequest(@NotBlank @Pattern(regexp = "^(JV|PV|RV|CV)$") String type, @NotNull LocalDate date,
                                 @Size(max = 60) @Pattern(regexp = TEXT) String reference,
                                 @Size(max = 150) @Pattern(regexp = TEXT) String counterparty,
                                 @Size(max = 40) @Pattern(regexp = "^[A-Za-z0-9/_.-]*$") String instrumentNo,
                                 @NotBlank @Size(max = 300) @Pattern(regexp = TEXT) String description,
                                 @NotEmpty @Size(min = 2, max = 100) List<@Valid VoucherLineRequest> lines) {
    }

    public record DecisionRequest(@Size(max = 300) @Pattern(regexp = TEXT) String note) {
    }

    public record ReverseRequest(@NotNull LocalDate date, @NotBlank @Size(max = 200) @Pattern(regexp = TEXT) String reason) {
    }

    public record ReasonRequest(@NotBlank @Size(max = 300) @Pattern(regexp = TEXT) String reason) {
    }

    /** The marketplace's tax identity. vatRateBps 1300 = 13%. */
    public record TaxSettingsRequest(@NotBlank @Size(max = 150) @Pattern(regexp = TEXT) String businessName,
                                     @NotBlank @Size(max = 300) @Pattern(regexp = TEXT) String businessAddress,
                                     @Pattern(regexp = "^([0-9]{9})?$") String pan, boolean vatRegistered,
                                     @Min(0) @Max(5000) int vatRateBps, @NotBlank @Pattern(regexp = "^[A-Z]{2,6}$") String invoicePrefix,
                                     boolean cbmsEnabled,
                                     @NotNull @DecimalMin("1.00") @Digits(integer = 12, fraction = 2) BigDecimal cashExpenseLimit,
                                     @NotNull @DecimalMin("1.00") @Digits(integer = 12, fraction = 2) BigDecimal cashTransactionCap) {
    }

    public record ChannelRequest(@NotBlank @Pattern(regexp = "^[0-9]{4,10}$") String accountCode) {
    }

    public record IdResponse(UUID id) {
    }

    public record EntryResponse(UUID id, String number, LocalDate entryDate, String entryDateBs, String kind, String sourceType,
                                String reference, String description, BigDecimal amount, String preparedBy, String approvedBy,
                                UUID reversesId, UUID reversedBy, Instant postedAt, String voucherType, String voucherTitle,
                                String counterparty, String instrumentNo, boolean cashOverLimit, String amountInWords,
                                List<JournalQueries.LineRow> lines) {

        public static EntryResponse from(JournalQueries.EntryRow r, List<JournalQueries.LineRow> lines) {
            return new EntryResponse(r.id(), r.number(), r.entryDate(), bs(r.entryDate()), r.kind(), r.sourceType(), r.reference(),
                    r.description(), r.amount(), r.preparedBy(), r.approvedBy(), r.reversesId(), r.reversedBy(), r.postedAt(),
                    r.voucherType(), Journal.VoucherType.valueOf(r.voucherType()).title(), r.counterparty(), r.instrumentNo(),
                    r.cashOverLimit(), r.amount() == null ? null : AmountInWords.of(r.amount()), lines);
        }
    }

    public record EntryPage(List<EntryResponse> content, int page, boolean more) {
    }

    /** name: e.g. "Shrawan 2082"; number 1 = Shrawan ... 12 = Ashadh. */
    public record PeriodResponse(UUID id, UUID fiscalYearId, String fiscalYear, String fiscalYearStatus, int number, String name,
                                 LocalDate startsOn, LocalDate endsOn, String status, Instant closedAt, String closedBy, long entries) {

        public static PeriodResponse from(JournalQueries.PeriodRow r) {
            return new PeriodResponse(r.id(), r.fiscalYearId(), r.fiscalLabel(), r.fiscalStatus(), r.number(),
                    new BsCalendar.BsDate(r.bsYear(), r.bsMonth(), 1).monthName() + " " + r.bsYear(), r.startsOn(), r.endsOn(), r.status(),
                    r.closedAt(), r.closedBy(), r.entries());
        }
    }

    /** Today in Nepal, in both calendars, and the fiscal year it belongs to. */
    public record TodayResponse(LocalDate date, String bsDate, String bsMonthName, String fiscalYear) {
    }
}
