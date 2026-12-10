package com.multivendor.marketplace.vendor.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.vendor.VendorErrorCode;
import com.multivendor.marketplace.vendor.domain.VendorRepository;
import com.multivendor.marketplace.vendor.payout.PayoutAccount;
import com.multivendor.marketplace.vendor.payout.PayoutAccountRepository;
import com.multivendor.marketplace.vendor.payout.PayoutAccountStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

/**
 * What settlement needs to pay a store and to invoice its commission: legal name, address and PAN, status, and the
 * verified payout account (number masked). Scope {@code vendor.payouts}, held by finance-service only.
 */
@RestController
@RequestMapping("/internal/v1/vendors")
@PreAuthorize("hasAuthority('SCOPE_vendor.payouts')")
public class InternalPayoutProfileController {

    private final VendorRepository vendors;
    private final PayoutAccountRepository accounts;

    public InternalPayoutProfileController(VendorRepository vendors, PayoutAccountRepository accounts) {
        this.vendors = vendors;
        this.accounts = accounts;
    }

    /**
     * @param account          the verified account payouts go to, or null
     * @param changePending    a newer account waits for verification: pay nothing until finance checks it
     * @param accountVerifiedAt when the current account was verified: settlement holds payouts for a while after a change
     */
    public record PayoutProfile(UUID vendorId, String businessName, String businessAddress, String pan, String status,
                                Account account, boolean changePending, Instant accountVerifiedAt) {
    }

    public record Account(String method, String accountName, String maskedNumber, String bankName, String bankBranch) {
    }

    /** The store's tax identity and payout account. Scope vendor.payouts. */
    @GetMapping("/{vendorId}/payout-profile")
    @Transactional(readOnly = true)
    public ApiResponse<PayoutProfile> profile(@PathVariable UUID vendorId) {
        var v = vendors.findById(vendorId).orElseThrow(() -> new BusinessException(VendorErrorCode.VENDOR_NOT_FOUND));
        PayoutAccount verified = accounts.findByVendorIdAndStatus(vendorId, PayoutAccountStatus.VERIFIED).orElse(null);
        boolean pending = accounts.findByVendorIdAndStatus(vendorId, PayoutAccountStatus.PENDING_VERIFICATION).isPresent();
        return ApiResponse.ok(new PayoutProfile(vendorId, v.getBusinessName(), v.getBusinessAddress(), v.getTaxNumber(), v.getStatus().name(),
                verified == null ? null : new Account(verified.getMethod().name(), verified.getAccountName(), verified.maskedAccountNumber(),
                        verified.getBankName(), verified.getBankBranch()),
                pending, verified == null ? null : verified.getReviewedAt()), "Payout profile loaded.");
    }
}
