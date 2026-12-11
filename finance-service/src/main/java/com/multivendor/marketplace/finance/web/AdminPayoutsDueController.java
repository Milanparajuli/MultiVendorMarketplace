package com.multivendor.marketplace.finance.web;

import com.multivendor.marketplace.finance.payout.PayoutsDue;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** What stores are owed today, for finance to pay by hand. ADMIN or FINANCE. */
@RestController
@RequestMapping("/api/v1/admin/finance/payouts-due")
@PreAuthorize("hasAnyRole('ADMIN', 'FINANCE')")
public class AdminPayoutsDueController {

    private final PayoutsDue payouts;

    public AdminPayoutsDueController(PayoutsDue payouts) {
        this.payouts = payouts;
    }

    /**
     * Every store with money outstanding, those due today first: approved and not yet transferred (pay now), or
     * ready for the next settlement. storesDue drives the "payouts due" alert.
     */
    @GetMapping
    public ApiResponse<PayoutsDue.Summary> today() {
        return ApiResponse.ok(payouts.today(), "Payouts due loaded.");
    }

    /** A store's delivered orders not yet paid to it (since its previous payout), with cash on delivery apart from online. */
    @GetMapping("/{vendorId}")
    public ApiResponse<PayoutsDue.StoreOrders> store(@PathVariable UUID vendorId) {
        return ApiResponse.ok(payouts.orders(vendorId), "Store orders loaded.");
    }
}
