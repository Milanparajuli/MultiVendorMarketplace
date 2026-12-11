package com.multivendor.marketplace.order.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.PageResponse;
import com.multivendor.marketplace.shared.persistence.Pages;
import com.multivendor.marketplace.shared.persistence.QueryPage;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import com.multivendor.marketplace.order.orders.OrderService;
import com.multivendor.marketplace.order.orders.OrderViews.SaleView;
import com.multivendor.marketplace.order.query.OrderQueryService;
import com.multivendor.marketplace.order.query.OrderRows.SaleSummaryRow;
import com.multivendor.marketplace.order.web.dto.OrderDtos.ReasonRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

/** A store's orders (its parts of customer orders). Needs MANAGE_ORDERS for the store. */
@Validated
@RestController
@RequestMapping("/api/v1/sales/vendors/{vendorId}/orders")
@RequiredArgsConstructor
public class VendorOrderController {

    private static final Set<String> SORTS = Set.of("placedAt", "acceptanceDueAt");

    private final OrderService orders;
    private final OrderQueryService queries;
    private final VendorAccess access;
    private final com.multivendor.marketplace.order.orders.ShippingLabels labels;

    /** The store's orders, optionally by status (e.g. AWAITING_ACCEPTANCE). Sort: placedAt (default, newest first) or acceptanceDueAt. Needs MANAGE_ORDERS. */
    @GetMapping
    public ApiResponse<PageResponse<SaleSummaryRow>> list(
            @PathVariable UUID vendorId,
            @RequestParam(required = false) @Pattern(regexp = "AWAITING_ACCEPTANCE|ACCEPTED|DISPATCHED|DELIVERY_FAILED|DELIVERED|REJECTED|CANCELLED") String status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(defaultValue = "placedAt,desc") @Pattern(regexp = "^[A-Za-z]+(,(asc|desc))?$") String sort) {
        access.require(vendorId, OrderService.VIEW);
        QueryPage query = QueryPage.of(Pages.request(page, size, sort, SORTS, Sort.by(Sort.Direction.DESC, "placedAt")));
        return ApiResponse.ok(queries.vendorOrders(vendorId, status, query), "Orders loaded.");
    }

    /**
     * Packing slips and shipping labels for up to 50 of the store's orders, in the order asked: recipient, phone,
     * address and the cash the courier collects. Only for accepted or dispatched orders; each print is audited.
     * Needs MANAGE_ORDERS.
     */
    @GetMapping("/labels")
    public ApiResponse<java.util.List<com.multivendor.marketplace.order.orders.ShippingLabels.ShippingLabel>> labels(
            @PathVariable UUID vendorId, @RequestParam @jakarta.validation.constraints.Size(min = 1, max = 50) java.util.List<UUID> ids) {
        return ApiResponse.ok(labels.labels(vendorId, ids), "Labels ready to print.");
    }

    /** One of the store's orders with its items and frozen commission rates. No customer contact details. Needs MANAGE_ORDERS. */
    @GetMapping("/{vendorOrderId}")
    public ApiResponse<SaleView> get(@PathVariable UUID vendorId, @PathVariable UUID vendorOrderId) {
        return ApiResponse.ok(orders.sale(vendorId, vendorOrderId), "Order loaded.");
    }

    /** Accept the order within the acceptance deadline (24 hours by default); otherwise it is cancelled automatically. Needs MANAGE_ORDERS. */
    @PostMapping("/{vendorOrderId}/accept")
    public ApiResponse<SaleView> accept(@PathVariable UUID vendorId, @PathVariable UUID vendorOrderId) {
        return ApiResponse.ok(orders.accept(vendorId, vendorOrderId), "Order accepted.");
    }

    /** Reject the order (e.g. item damaged): only this store's part is cancelled and its stock released. Needs MANAGE_ORDERS. */
    @PostMapping("/{vendorOrderId}/reject")
    public ApiResponse<SaleView> reject(@PathVariable UUID vendorId, @PathVariable UUID vendorOrderId,
                                        @Valid @RequestBody ReasonRequest body) {
        return ApiResponse.ok(orders.reject(vendorId, vendorOrderId, body.text()), "Order rejected.");
    }

    /** Hand the parcel to the courier. Prepaid orders must be fully paid first (readyToShip). Needs MANAGE_ORDERS. */
    @PostMapping("/{vendorOrderId}/dispatch")
    public ApiResponse<SaleView> dispatch(@PathVariable UUID vendorId, @PathVariable UUID vendorOrderId) {
        return ApiResponse.ok(orders.dispatch(vendorId, vendorOrderId), "Order dispatched.");
    }
}
