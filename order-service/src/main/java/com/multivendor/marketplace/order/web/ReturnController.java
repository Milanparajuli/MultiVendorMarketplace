package com.multivendor.marketplace.order.web;

import com.multivendor.marketplace.order.orders.OrderService;
import com.multivendor.marketplace.order.orders.ReturnReason;
import com.multivendor.marketplace.order.orders.ReturnService;
import com.multivendor.marketplace.order.query.OrderQueryService;
import com.multivendor.marketplace.order.query.OrderRows.ReturnRow;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.PageResponse;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import com.multivendor.marketplace.shared.persistence.Pages;
import com.multivendor.marketplace.shared.persistence.QueryPage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.multivendor.marketplace.order.web.dto.OrderDtos.SAFE_TEXT;

/**
 * Returns of delivered items: customers ask, stores approve or reject and record what arrives, staff follow them.
 * A received return lowers what its order owes; the order then shows the refund due, which finance pays with the
 * payment service's refund flow.
 */
@Validated
@RestController
@RequiredArgsConstructor
public class ReturnController {

    private static final String STATUS = "REQUESTED|CANCELLED|APPROVED|REJECTED|RECEIVED";
    private static final Set<String> SORTS = Set.of("requestedAt");

    private final ReturnService returns;
    private final OrderQueryService queries;
    private final VendorAccess access;

    public record ReturnRequest(@NotNull UUID vendorOrderId, @NotNull UUID variantId, @Min(1) @Max(1000) int quantity,
                                @NotNull ReturnReason reason, @Size(max = 1000) @Pattern(regexp = "^[^<>\\x00-\\x09\\x0B\\x0C\\x0E-\\x1F\\x7F]*$") String details) {
    }

    public record DecisionRequest(@Size(max = 500) @Pattern(regexp = SAFE_TEXT) String note) {
    }

    public record RejectRequest(@NotBlank @Size(min = 5, max = 500) @Pattern(regexp = SAFE_TEXT) String note) {
    }

    public record ReceivedRequest(@NotNull Boolean resaleable) {
    }

    // ---- customer ---------------------------------------------------------------------------------------------

    /** Ask to return units of a delivered item while its return window is open. One open request can cover several units. */
    @PostMapping("/api/v1/orders/returns")
    public ResponseEntity<ApiResponse<List<ReturnRow>>> request(@Valid @RequestBody ReturnRequest body) {
        String details = body.details() == null || body.details().isBlank() ? null : body.details().strip();
        returns.request(body.vendorOrderId(), body.variantId(), body.quantity(), body.reason(), details);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(
                queries.customerReturns(CurrentUser.require().id(), null), "Return requested. The store will reply soon."));
    }

    /** The signed-in customer's returns, newest first; optionally for one order. */
    @GetMapping("/api/v1/orders/returns")
    public ApiResponse<List<ReturnRow>> mine(@RequestParam(required = false) UUID orderId) {
        return ApiResponse.ok(queries.customerReturns(CurrentUser.require().id(), orderId), "Returns loaded.");
    }

    /** Withdraw a request the store has not answered yet. */
    @PostMapping("/api/v1/orders/returns/{returnId}/cancel")
    public ApiResponse<Void> cancel(@PathVariable UUID returnId) {
        returns.cancel(returnId);
        return ApiResponse.ok("Return request withdrawn.");
    }

    // ---- store ------------------------------------------------------------------------------------------------

    /** The store's returns, newest first, optionally by status. Needs MANAGE_ORDERS. */
    @GetMapping("/api/v1/sales/vendors/{vendorId}/returns")
    public ApiResponse<PageResponse<ReturnRow>> forStore(@PathVariable UUID vendorId,
                                                         @RequestParam(required = false) @Pattern(regexp = STATUS) String status,
                                                         @RequestParam(defaultValue = "0") @Min(0) int page,
                                                         @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        access.require(vendorId, OrderService.PERMISSION);
        return ApiResponse.ok(queries.returns(vendorId, status, page(page, size)), "Returns loaded.");
    }

    /** Agree to take the units back; the customer sends them. Needs MANAGE_ORDERS. */
    @PostMapping("/api/v1/sales/vendors/{vendorId}/returns/{returnId}/approve")
    public ApiResponse<Void> approve(@PathVariable UUID vendorId, @PathVariable UUID returnId,
                                     @Valid @RequestBody(required = false) DecisionRequest body) {
        String note = body == null || body.note() == null || body.note().isBlank() ? null : body.note().strip();
        returns.decide(vendorId, returnId, true, note);
        return ApiResponse.ok("Return approved.");
    }

    /** Refuse, with a reason the customer sees. Needs MANAGE_ORDERS. */
    @PostMapping("/api/v1/sales/vendors/{vendorId}/returns/{returnId}/reject")
    public ApiResponse<Void> reject(@PathVariable UUID vendorId, @PathVariable UUID returnId, @Valid @RequestBody RejectRequest body) {
        returns.decide(vendorId, returnId, false, body.note().strip());
        return ApiResponse.ok("Return rejected.");
    }

    /** The units arrived: resaleable ones go back on sale, others are recorded as damaged. The order then owes the return's amount less, and shows it as refund due. Needs MANAGE_ORDERS. */
    @PostMapping("/api/v1/sales/vendors/{vendorId}/returns/{returnId}/received")
    public ApiResponse<Void> received(@PathVariable UUID vendorId, @PathVariable UUID returnId, @Valid @RequestBody ReceivedRequest body) {
        returns.receive(vendorId, returnId, body.resaleable());
        return ApiResponse.ok("Return received. The refund is now due to the customer.");
    }

    // ---- staff ------------------------------------------------------------------------------------------------

    /** Every store's returns, newest first, optionally by status. MODERATOR, FINANCE or ADMIN. */
    @GetMapping("/api/v1/admin/orders/returns")
    @PreAuthorize("hasAnyRole('MODERATOR', 'FINANCE', 'ADMIN')")
    public ApiResponse<PageResponse<ReturnRow>> all(@RequestParam(required = false) @Pattern(regexp = STATUS) String status,
                                                    @RequestParam(defaultValue = "0") @Min(0) int page,
                                                    @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.ok(queries.returns(null, status, page(page, size)), "Returns loaded.");
    }

    private static QueryPage page(int page, int size) {
        return QueryPage.of(Pages.request(page, size, "requestedAt,desc", SORTS, Sort.by(Sort.Direction.DESC, "requestedAt")));
    }
}
