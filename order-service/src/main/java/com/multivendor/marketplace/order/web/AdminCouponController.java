package com.multivendor.marketplace.order.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.order.coupon.CouponService;
import com.multivendor.marketplace.order.web.dto.OrderDtos.CouponRequest;
import com.multivendor.marketplace.order.web.dto.OrderDtos.CouponResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Marketplace-funded coupons. ADMIN only. */
@RestController
@RequestMapping("/api/v1/admin/coupons")
@PreAuthorize("hasRole('ADMIN')")
@com.multivendor.marketplace.shared.kernel.tenant.RequiresFeature(com.multivendor.marketplace.shared.kernel.tenant.Feature.COUPONS)
@RequiredArgsConstructor
public class AdminCouponController {

    private final CouponService coupons;

    /** All coupons, newest first, with how often each was used. ADMIN only. */
    @GetMapping
    public ApiResponse<List<CouponResponse>> list() {
        return ApiResponse.ok(coupons.list().stream().map(CouponResponse::from).toList(), "Coupons loaded.");
    }

    /** Create a coupon (codes are stored in upper case and must be unique). ADMIN only. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<ApiResponse<CouponResponse>> create(@Valid @RequestBody CouponRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(CouponResponse.from(coupons.create(body.code(), body.toTerms())), "Coupon created."));
    }

    /** Change a coupon's terms or switch it off. The code cannot change. Orders already placed keep their discount. ADMIN only. */
    @PutMapping("/{couponId}")
    public ApiResponse<CouponResponse> update(@PathVariable UUID couponId, @Valid @RequestBody CouponRequest body) {
        return ApiResponse.ok(CouponResponse.from(coupons.update(couponId, body.toTerms())), "Coupon updated.");
    }
}
