package com.multivendor.marketplace.accounting.web;

import com.multivendor.marketplace.accounting.AccountingErrorCode;
import com.multivendor.marketplace.accounting.invoice.Invoices;
import com.multivendor.marketplace.accounting.query.TaxQueries;
import com.multivendor.marketplace.accounting.tax.Purchases;
import com.multivendor.marketplace.accounting.tax.TaxReturns;
import com.multivendor.marketplace.accounting.web.dto.AccountingDtos.IdResponse;
import com.multivendor.marketplace.accounting.web.dto.TaxDtos.*;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** IRD documents and books: invoices, credit notes, suppliers' bills, VAT and TDS returns and deposits. */
@RestController
@RequestMapping("/api/v1/admin/accounting/tax")
@PreAuthorize("hasAnyRole('ADMIN', 'FINANCE')")
@Validated
public class TaxController {

    private final Invoices invoices;
    private final Purchases purchases;
    private final TaxReturns returns;
    private final TaxQueries queries;

    public TaxController(Invoices invoices, Purchases purchases, TaxReturns returns, TaxQueries queries) {
        this.invoices = invoices;
        this.purchases = purchases;
        this.returns = returns;
        this.queries = queries;
    }

    /** The Sales Book: invoices and credit notes issued in a date range, optionally to stores or customers. Administrators and finance. */
    @GetMapping("/sales-book")
    public ApiResponse<List<TaxQueries.InvoiceRow>> salesBook(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                              @RequestParam(required = false) @Pattern(regexp = "^(VENDOR|CUSTOMER)$") String buyerType) {
        range(from, to);
        return ApiResponse.ok(queries.salesBook(from, to, buyerType), "Sales book loaded.");
    }

    /** An invoice or credit note with everything printed on it. Administrators and finance. */
    @GetMapping("/invoices/{invoiceId}")
    public ApiResponse<TaxQueries.PrintableInvoice> invoice(@PathVariable UUID invoiceId) {
        return ApiResponse.ok(queries.invoice(invoiceId).orElseThrow(() -> new BusinessException(AccountingErrorCode.INVOICE_NOT_FOUND)),
                "Invoice loaded.");
    }

    /** Counts a print; prints after the first are copies. Administrators and finance. */
    @PostMapping("/invoices/{invoiceId}/print")
    public ApiResponse<PrintResponse> print(@PathVariable UUID invoiceId) {
        return ApiResponse.ok(new PrintResponse(invoices.printed(invoiceId)), "Print recorded.");
    }

    /** Credits part or all of a delivery invoice; the customer is owed the amount. Administrators and finance. */
    @PostMapping("/invoices/{invoiceId}/credit-notes")
    public ResponseEntity<ApiResponse<IdResponse>> credit(@PathVariable UUID invoiceId, @Valid @RequestBody CreditNoteRequest body) {
        UUID id = invoices.creditDelivery(invoiceId, body.taxableAmount(), body.reason());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(new IdResponse(id), "Credit note issued."));
    }

    /** Suppliers the marketplace buys from. Administrators and finance. */
    @GetMapping("/suppliers")
    public ApiResponse<List<TaxQueries.Supplier>> suppliers() {
        return ApiResponse.ok(queries.suppliers(), "Suppliers listed.");
    }

    /** Adds a supplier; a VAT-registered one needs a PAN. Administrators and finance. */
    @PostMapping("/suppliers")
    public ResponseEntity<ApiResponse<IdResponse>> addSupplier(@Valid @RequestBody SupplierRequest body) {
        UUID id = purchases.addSupplier(body.name().strip(), body.pan(), body.vatRegistered(), body.address());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(new IdResponse(id), "Supplier added."));
    }

    /** The Purchase Book for a date range. Administrators and finance. */
    @GetMapping("/purchase-book")
    public ApiResponse<List<TaxQueries.BillRow>> purchaseBook(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        range(from, to);
        return ApiResponse.ok(queries.purchaseBook(from, to), "Purchase book loaded.");
    }

    /** Records a supplier's bill when it arrives. Administrators and finance. */
    @PostMapping("/bills")
    public ResponseEntity<ApiResponse<IdResponse>> recordBill(@Valid @RequestBody BillRequest body) {
        UUID id = purchases.recordBill(body.supplierId(), body.billNumber(), body.billDate(), body.expenseAccount(), body.description(),
                body.taxableAmount(), body.vatAmount(), body.tdsRule());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(new IdResponse(id), "Bill recorded."));
    }

    /** Pays a bill, withholding TDS; never by whoever recorded it. Administrators and finance. */
    @PostMapping("/bills/{billId}/pay")
    public ApiResponse<Void> payBill(@PathVariable UUID billId, @Valid @RequestBody PayBillRequest body) {
        purchases.payBill(billId, body.paymentAccount(), body.paidOn(), body.reference());
        return ApiResponse.ok(null, "Bill paid.");
    }

    /** TDS rules by type of payment. Administrators and finance. */
    @GetMapping("/tds-rules")
    public ApiResponse<List<TaxQueries.TdsRule>> tdsRules() {
        return ApiResponse.ok(queries.tdsRules(), "TDS rules listed.");
    }

    /** The TDS register for the e-TDS return. Administrators and finance. */
    @GetMapping("/tds-register")
    public ApiResponse<List<TaxQueries.TdsRow>> tdsRegister(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        range(from, to);
        return ApiResponse.ok(queries.tdsRegister(from, to), "TDS register loaded.");
    }

    /** A BS month's VAT return and TDS to deposit, due on the 25th of the next month. Administrators and finance. */
    @GetMapping("/periods/{periodId}/return")
    public ApiResponse<TaxReturns.VatReturn> vatReturn(@PathVariable UUID periodId) {
        return ApiResponse.ok(returns.vatReturn(periodId), "Return computed.");
    }

    /** VAT and TDS deposits with IRD. Administrators and finance. */
    @GetMapping("/deposits")
    public ApiResponse<List<TaxQueries.Deposit>> deposits() {
        return ApiResponse.ok(queries.deposits(), "Deposits listed.");
    }

    /** Records a VAT or TDS deposit with its challan number. Administrators and finance. */
    @PostMapping("/deposits")
    public ResponseEntity<ApiResponse<IdResponse>> deposit(@Valid @RequestBody DepositRequest body) {
        UUID id = returns.deposit(body.kind(), body.periodId(), body.amount(), body.challan(), body.depositedOn(), body.bankAccount());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(new IdResponse(id), "Deposit recorded."));
    }

    private static void range(LocalDate from, LocalDate to) {
        if (to.isBefore(from) || to.isAfter(from.plusDays(400))) {
            throw new BusinessException(AccountingErrorCode.INVALID_DATE_RANGE);
        }
    }
}
