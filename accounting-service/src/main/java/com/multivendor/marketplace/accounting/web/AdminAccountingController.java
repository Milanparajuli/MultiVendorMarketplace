package com.multivendor.marketplace.accounting.web;

import com.multivendor.marketplace.accounting.AccountingErrorCode;
import com.multivendor.marketplace.accounting.calendar.BsCalendar;
import com.multivendor.marketplace.accounting.ledger.Bookkeeping;
import com.multivendor.marketplace.accounting.ledger.Journal;
import com.multivendor.marketplace.accounting.query.JournalQueries;
import com.multivendor.marketplace.accounting.tax.TaxSettings;
import com.multivendor.marketplace.accounting.web.dto.AccountingDtos.*;
import static com.multivendor.marketplace.accounting.web.dto.AccountingDtos.bs;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** The books for marketplace finance staff: chart, journal, vouchers, periods and settings. */
@RestController
@RequestMapping("/api/v1/admin/accounting")
@PreAuthorize("hasAnyRole('ADMIN', 'FINANCE')")
@Validated
public class AdminAccountingController {

    private final Bookkeeping books;
    private final JournalQueries queries;
    private final TaxSettings tax;
    private final JsonMapper json;
    private final Clock clock;
    private final com.multivendor.marketplace.accounting.calendar.FiscalCalendar calendar;

    public AdminAccountingController(Bookkeeping books, JournalQueries queries, TaxSettings tax, JsonMapper json, Clock clock,
                                     com.multivendor.marketplace.accounting.calendar.FiscalCalendar calendar) {
        this.calendar = calendar;
        this.books = books;
        this.queries = queries;
        this.tax = tax;
        this.json = json;
        this.clock = clock;
    }

    /** Today's date in Nepal in both calendars, and its fiscal year. Administrators and finance. */
    @GetMapping("/calendar/today")
    public ApiResponse<TodayResponse> today() {
        LocalDate date = BsCalendar.nepalDate(clock.instant());
        BsCalendar.BsDate bs = BsCalendar.toBs(date);
        return ApiResponse.ok(new TodayResponse(date, bs.toString(), bs.monthName(), BsCalendar.fiscalLabel(bs.fiscalYear())), "Date found.");
    }

    /** The chart of accounts with each account's balance (debit-positive). Administrators and finance. */
    @GetMapping("/accounts")
    public ApiResponse<List<JournalQueries.AccountRow>> accounts() {
        return ApiResponse.ok(queries.accounts(), "Accounts listed.");
    }

    /** Adds an account to the chart. Codes are unique and never reused. Administrators and finance. */
    @PostMapping("/accounts")
    public ResponseEntity<ApiResponse<IdResponse>> addAccount(@Valid @RequestBody AccountRequest body) {
        UUID id = books.addAccount(new Bookkeeping.AccountChange(body.code(), body.name(), body.type(), body.description(),
                body.reportGroup(), body.taxDeductible() == null || body.taxDeductible()));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(new IdResponse(id), "Account added."));
    }

    /** Renames, closes or reopens an account; control accounts cannot be changed and an account with a balance cannot close. */
    @PutMapping("/accounts/{code}")
    public ApiResponse<Void> changeAccount(@PathVariable @Pattern(regexp = "^[0-9]{4,10}$") String code, @Valid @RequestBody AccountUpdateRequest body) {
        books.changeAccount(code, body.name(), body.description(), body.active(), body.reportGroup(),
                body.taxDeductible() == null || body.taxDeductible());
        return ApiResponse.ok(null, "Account updated.");
    }

    /** Journal entries dated in the range (at most about a year), newest first. Administrators and finance. */
    @GetMapping("/journal")
    public ApiResponse<EntryPage> journal(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                          @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                          @RequestParam(required = false) @Pattern(regexp = "^(AUTO|MANUAL|REVERSAL|CLOSING)$") String kind,
                                          @RequestParam(required = false) @Pattern(regexp = "^(JV|PV|RV|CV)$") String type,
                                          @RequestParam(defaultValue = "false") boolean cashOverLimit,
                                          @RequestParam(required = false) @jakarta.validation.constraints.Size(max = 60) String q,
                                          @RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page,
                                          @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size) {
        if (from.isAfter(to) || from.plusDays(400).isBefore(to)) {
            throw new BusinessException(AccountingErrorCode.INVALID_DATE_RANGE);
        }
        var rows = queries.entries(new JournalQueries.EntryFilter(from, to, kind, type, cashOverLimit,
                q == null || q.isBlank() ? null : q.strip()), page, size);
        boolean more = rows.size() > size;
        var shown = (more ? rows.subList(0, size) : rows).stream().map(r -> EntryResponse.from(r, List.of())).toList();
        return ApiResponse.ok(new EntryPage(shown, page, more), "Entries listed.");
    }

    /** One entry with its lines. Administrators and finance. */
    @GetMapping("/journal/{entryId}")
    public ApiResponse<EntryResponse> entry(@PathVariable UUID entryId) {
        var row = queries.entry(entryId).orElseThrow(() -> new BusinessException(AccountingErrorCode.ENTRY_NOT_FOUND));
        return ApiResponse.ok(EntryResponse.from(row, queries.lines(entryId)), "Entry found.");
    }

    /** Corrects an entry with its mirror image dated in an open period; once per entry. Administrators and finance. */
    @PostMapping("/journal/{entryId}/reverse")
    public ApiResponse<IdResponse> reverse(@PathVariable UUID entryId, @Valid @RequestBody ReverseRequest body) {
        return ApiResponse.ok(new IdResponse(books.reverse(entryId, body.date(), body.reason()).id()), "Entry reversed.");
    }

    public record VoucherResponse(UUID id, LocalDate entryDate, String entryDateBs, String reference, String description,
                                  List<Bookkeeping.VoucherLine> lines, String status, String preparedBy, String decidedBy,
                                  java.time.Instant decidedAt, String decisionNote, UUID entryId, java.time.Instant createdAt,
                                  String voucherType, String counterparty, String instrumentNo, boolean cashOverLimit) {
    }

    /** Manual vouchers, newest first, optionally by status (PENDING, POSTED, REJECTED). Administrators and finance. */
    @GetMapping("/vouchers")
    public ApiResponse<List<VoucherResponse>> vouchers(@RequestParam(required = false) @Pattern(regexp = "^(PENDING|POSTED|REJECTED)$") String status,
                                                       @RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page) {
        var rows = queries.vouchers(status, page, 50);
        return ApiResponse.ok(rows.stream().limit(50).map(r -> new VoucherResponse(r.id(), r.entryDate(), bs(r.entryDate()), r.reference(),
                r.description(), json.readValue(r.lines(), new TypeReference<List<Bookkeeping.VoucherLine>>() {
                }), r.status(), r.preparedBy(), r.decidedBy(), r.decidedAt(), r.decisionNote(), r.entryId(), r.createdAt(), r.voucherType(),
                r.counterparty(), r.instrumentNo(), r.cashOverLimit())).toList(),
                "Vouchers listed.");
    }

    /** Prepares a manual voucher (balanced; not to control accounts); a second person approves it. Administrators and finance. */
    @PostMapping("/vouchers")
    public ResponseEntity<ApiResponse<IdResponse>> prepare(@Valid @RequestBody VoucherRequest body) {
        UUID id = books.prepareVoucher(new Bookkeeping.VoucherHeader(Journal.VoucherType.valueOf(body.type()), body.date(), body.reference(),
                body.description(), body.counterparty(), body.instrumentNo()), body.lines().stream()
                .map(l -> new Bookkeeping.VoucherLine(l.accountCode(), l.debit(), l.credit(), l.memo())).toList());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(new IdResponse(id), "Voucher prepared."));
    }

    /** Approves and posts a voucher. Never by the person who prepared it. Administrators and finance. */
    @PostMapping("/vouchers/{voucherId}/approve")
    public ApiResponse<IdResponse> approve(@PathVariable UUID voucherId, @Valid @RequestBody(required = false) DecisionRequest body) {
        return ApiResponse.ok(new IdResponse(books.decideVoucher(voucherId, true, body == null ? null : body.note())), "Voucher posted.");
    }

    /** Rejects a voucher with an optional note. Never by the person who prepared it. Administrators and finance. */
    @PostMapping("/vouchers/{voucherId}/reject")
    public ApiResponse<Void> reject(@PathVariable UUID voucherId, @Valid @RequestBody(required = false) DecisionRequest body) {
        books.decideVoucher(voucherId, false, body == null ? null : body.note());
        return ApiResponse.ok(null, "Voucher rejected.");
    }

    /** Fiscal years' months (BS), newest first, with their status; the current year always included. Administrators and finance. */
    @GetMapping("/periods")
    public ApiResponse<List<PeriodResponse>> periods() {
        calendar.today();
        return ApiResponse.ok(queries.periods().stream().map(PeriodResponse::from).toList(), "Periods listed.");
    }

    /** Closes a month that has ended, after the earlier ones and once no voucher waits in it. Administrators and finance. */
    @PostMapping("/periods/{periodId}/close")
    public ApiResponse<Void> close(@PathVariable UUID periodId) {
        books.closePeriod(periodId);
        return ApiResponse.ok(null, "Period closed.");
    }

    /** Reopens the latest closed month of an open fiscal year, with a reason. Administrators only. */
    @PostMapping("/periods/{periodId}/reopen")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Void> reopen(@PathVariable UUID periodId, @Valid @RequestBody ReasonRequest body) {
        books.reopenPeriod(periodId, body.reason());
        return ApiResponse.ok(null, "Period reopened.");
    }

    /** Closes a fiscal year whose months are closed, moving its result to retained earnings. Administrators only. */
    @PostMapping("/fiscal-years/{fiscalYearId}/close")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Void> closeYear(@PathVariable UUID fiscalYearId) {
        books.closeFiscalYear(fiscalYearId);
        return ApiResponse.ok(null, "Fiscal year closed.");
    }

    /** The marketplace's PAN, VAT registration and rate, and invoice prefix. Administrators and finance. */
    @GetMapping("/settings/tax")
    public ApiResponse<TaxSettings.Settings> taxSettings() {
        return ApiResponse.ok(tax.current(), "Tax settings found.");
    }

    /** Changes the tax identity; a VAT-registered business needs its PAN. Administrators only. */
    @PutMapping("/settings/tax")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<TaxSettings.Settings> changeTax(@Valid @RequestBody TaxSettingsRequest b) {
        return ApiResponse.ok(tax.update(b.businessName().strip(), b.businessAddress().strip(), b.pan(), b.vatRegistered(), b.vatRateBps(),
                b.invoicePrefix(), b.cbmsEnabled(), b.cashExpenseLimit(), b.cashTransactionCap(), CurrentUser.require().id().toString()), "Tax settings saved.");
    }

    /** Which cash, bank or wallet account each payment channel is booked to. Administrators and finance. */
    @GetMapping("/settings/channels")
    public ApiResponse<List<JournalQueries.ChannelRow>> channels() {
        return ApiResponse.ok(queries.channels(), "Channels listed.");
    }

    /** Books a channel (ESEWA, KHALTI, BANK_TRANSFER, QR, CASH_ON_DELIVERY, PAYOUT) to another cash, bank or wallet account. Administrators only. */
    @PutMapping("/settings/channels/{channel}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Void> setChannel(@PathVariable @Pattern(regexp = "^(ESEWA|KHALTI|BANK_TRANSFER|QR|CASH_ON_DELIVERY|PAYOUT)$") String channel,
                                        @Valid @RequestBody ChannelRequest body) {
        books.setChannel(channel, queries.accountId(body.accountCode()));
        return ApiResponse.ok(null, "Channel updated.");
    }
}
