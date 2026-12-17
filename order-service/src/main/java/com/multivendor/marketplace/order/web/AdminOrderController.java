package com.multivendor.marketplace.order.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.PageResponse;
import com.multivendor.marketplace.shared.persistence.Pages;
import com.multivendor.marketplace.shared.persistence.QueryPage;
import com.multivendor.marketplace.order.orders.OrderService;
import com.multivendor.marketplace.order.orders.OrderViews.CustomerOrderView;
import com.multivendor.marketplace.order.orders.OrderWorkflow.DeliveryRecord;
import com.multivendor.marketplace.order.query.OrderQueryMapper.AdminFilter;
import com.multivendor.marketplace.order.query.OrderQueryService;
import com.multivendor.marketplace.order.query.OrderRows.AdminOrderRow;
import com.multivendor.marketplace.order.web.dto.OrderDtos.DeliveryRequest;
import com.multivendor.marketplace.order.web.dto.OrderDtos.ReasonRequest;
import com.multivendor.marketplace.order.web.dto.OrderDtos.StaffCancelRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** Order follow-up and delivery recording for marketplace staff. MODERATOR or ADMIN; FINANCE may read. */
@Validated
@RestController
@RequestMapping("/api/v1/admin/orders")
@RequiredArgsConstructor
public class AdminOrderController {

    private static final Set<String> SORTS = Set.of("placedAt", "totalPayable");

    private final OrderService orders;
    private final OrderQueryService queries;
    private final com.multivendor.marketplace.order.report.PartItems partItems;
    private final com.multivendor.marketplace.order.checkout.DailyOrderLimit dailyLimit;

    /** Orders placed today (Nepal time) against the plan's daily limit. MODERATOR, FINANCE or ADMIN. */
    @GetMapping("/daily-limit")
    @PreAuthorize("hasAnyRole('MODERATOR', 'FINANCE', 'ADMIN')")
    public ApiResponse<com.multivendor.marketplace.order.checkout.DailyOrderLimit.Today> dailyLimit() {
        return ApiResponse.ok(dailyLimit.today(), "Today's orders.");
    }

    /** All orders, filtered by status, payment status, order number, customer or placement time. MODERATOR, FINANCE or ADMIN. */
    @GetMapping
    @PreAuthorize("hasAnyRole('MODERATOR', 'FINANCE', 'ADMIN')")
    public ApiResponse<PageResponse<AdminOrderRow>> list(
            @RequestParam(required = false) @Pattern(regexp = "PLACED|CONFIRMED|PARTIALLY_DISPATCHED|DISPATCHED|PARTIALLY_DELIVERED|DELIVERED|PARTIALLY_CANCELLED|CANCELLED") String status,
            @RequestParam(required = false) @Pattern(regexp = "UNPAID|PARTIALLY_PAID|PAID|OVERPAID|PARTIALLY_REFUNDED|REFUNDED") String paymentStatus,
            @RequestParam(required = false) @Pattern(regexp = "^(" + com.multivendor.marketplace.shared.kernel.time.FiscalReference.REGEX + "|[0-9]{4}/[0-9]{2}-[0-9]{6}|HB-[0-9]{4,12})$") String orderNumber,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(defaultValue = "placedAt,desc") @Pattern(regexp = "^[A-Za-z]+(,(asc|desc))?$") String sort) {
        QueryPage query = QueryPage.of(Pages.request(page, size, sort, SORTS, Sort.by(Sort.Direction.DESC, "placedAt")));
        return ApiResponse.ok(queries.adminOrders(new AdminFilter(status, paymentStatus, orderNumber, customerId, from, to), query),
                "Orders loaded.");
    }

    /**
     * What customers bought in these store parts (vendor orders, at most 200): customer, items, prices and commission,
     * for finance to check a store's payout against the goods. FINANCE or ADMIN.
     */
    @GetMapping("/vendor-order-items")
    @PreAuthorize("hasAnyRole('FINANCE', 'ADMIN')")
    public ApiResponse<java.util.List<com.multivendor.marketplace.order.report.PartItems.Part>> partItems(
            @RequestParam @jakarta.validation.constraints.Size(min = 1, max = com.multivendor.marketplace.order.report.PartItems.MAX_PARTS)
            java.util.List<UUID> ids) {
        return ApiResponse.ok(partItems.of(new java.util.LinkedHashSet<>(ids)), "Order items loaded.");
    }

    /** Any order with its full status history. MODERATOR, FINANCE or ADMIN. */
    @GetMapping("/{orderId}")
    @PreAuthorize("hasAnyRole('MODERATOR', 'FINANCE', 'ADMIN')")
    public ApiResponse<CustomerOrderView> get(@PathVariable UUID orderId) {
        return ApiResponse.ok(orders.anyOrder(orderId), "Order loaded.");
    }

    /** Cancel parts not yet dispatched: one store's part (vendorOrderId) or all of them. MODERATOR or ADMIN. */
    @PostMapping("/{orderId}/cancel")
    @PreAuthorize("hasAnyRole('MODERATOR', 'ADMIN')")
    public ApiResponse<CustomerOrderView> cancel(@PathVariable UUID orderId, @Valid @RequestBody StaffCancelRequest body) {
        return ApiResponse.ok(orders.staffCancel(orderId, body.vendorOrderId(), body.reason().strip()), "Order cancelled.");
    }

    /** Record a delivery attempt for a dispatched part: delivered with proof, or failed with reason and cost bearer. MODERATOR or ADMIN. */
    @PostMapping("/vendor-orders/{vendorOrderId}/delivery")
    @PreAuthorize("hasAnyRole('MODERATOR', 'ADMIN')")
    public ApiResponse<CustomerOrderView> delivery(@PathVariable UUID vendorOrderId, @Valid @RequestBody DeliveryRequest body) {
        DeliveryRecord record = new DeliveryRecord(body.proofType(), body.proofReference() == null ? null : body.proofReference().strip(),
                body.failureReason(), body.costBorneBy(), body.notes() == null || body.notes().isBlank() ? null : body.notes().strip());
        return "DELIVERED".equals(body.outcome())
                ? ApiResponse.ok(orders.delivered(vendorOrderId, record), "Delivery recorded.")
                : ApiResponse.ok(orders.deliveryFailed(vendorOrderId, record), "Failed delivery attempt recorded.");
    }

    /** After a failed attempt, the courier tries again. MODERATOR or ADMIN. */
    @PostMapping("/vendor-orders/{vendorOrderId}/reattempt")
    @PreAuthorize("hasAnyRole('MODERATOR', 'ADMIN')")
    public ApiResponse<CustomerOrderView> reattempt(@PathVariable UUID vendorOrderId) {
        return ApiResponse.ok(orders.reattempt(vendorOrderId), "Delivery will be attempted again.");
    }

    /** After a failed attempt, the goods go back to the store and this part is cancelled. The store restocks what is resaleable. MODERATOR or ADMIN. */
    @PostMapping("/vendor-orders/{vendorOrderId}/return-to-vendor")
    @PreAuthorize("hasAnyRole('MODERATOR', 'ADMIN')")
    public ApiResponse<CustomerOrderView> returnToVendor(@PathVariable UUID vendorOrderId, @Valid @RequestBody ReasonRequest body) {
        return ApiResponse.ok(orders.returnedToVendor(vendorOrderId, body.text()), "Goods returned to the store; this part is cancelled.");
    }
}
