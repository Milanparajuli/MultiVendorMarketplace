package com.multivendor.marketplace.vendor.application;

import com.multivendor.marketplace.vendor.domain.VendorStatus;

/** A moderator's decision on an application. */
public enum ReviewDecision {
    APPROVE(VendorStatus.ACTIVE),
    REQUEST_INFO(VendorStatus.NEEDS_INFO),
    REJECT(VendorStatus.REJECTED);

    private final VendorStatus target;

    ReviewDecision(VendorStatus target) {
        this.target = target;
    }

    public VendorStatus target() {
        return target;
    }
}
