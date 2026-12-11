package com.multivendor.marketplace.order.web;

import com.multivendor.marketplace.order.coupon.CouponService;
import com.multivendor.marketplace.order.web.dto.OrderDtos.OfferResponse;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.tenant.Feature;
import com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The marketplace's automatic offers running now, for the storefront. Public; empty when the plan has no coupons. */
@RestController
@RequiredArgsConstructor
public class OfferController {

    private final CouponService coupons;
    private final TenantEntitlements entitlements;

    @GetMapping("/api/v1/offers")
    public ApiResponse<List<OfferResponse>> offers() {
        List<OfferResponse> offers = entitlements.has(Feature.COUPONS)
                ? coupons.runningOffers().stream().map(OfferResponse::from).toList() : List.of();
        return ApiResponse.ok(offers, "Offers loaded.");
    }
}
