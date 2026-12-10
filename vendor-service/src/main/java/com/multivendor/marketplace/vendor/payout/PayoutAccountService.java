package com.multivendor.marketplace.vendor.payout;

import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.persistence.FieldEncryptor;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.vendor.VendorErrorCode;
import com.multivendor.marketplace.vendor.domain.Vendor;
import com.multivendor.marketplace.vendor.domain.VendorRepository;
import com.multivendor.marketplace.vendor.member.VendorAccess;
import com.multivendor.marketplace.vendor.member.VendorPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Payout account submission and verification. Fraud guard: changing the account never redirects payouts
 * until finance verifies the new one, and nobody can verify an account of a vendor they belong to.
 */
@Service
@RequiredArgsConstructor
public class PayoutAccountService {

    private final PayoutAccountRepository accounts;
    private final VendorRepository vendors;
    private final VendorAccess access;
    private final FieldEncryptor encryptor;
    private final AuditTrail audit;
    private final Clock clock;

    /** Submits a new account for verification; replaces any account still waiting for verification. */
    @Transactional
    public PayoutAccount submit(UUID vendorId, PayoutMethod method, String accountName, String accountNumber,
                                String bankName, String bankBranch) {
        access.require(vendorId, VendorPermission.MANAGE_PAYOUTS);
        Vendor vendor = vendors.findById(vendorId).orElseThrow(() -> new BusinessException(VendorErrorCode.VENDOR_NOT_FOUND));
        if (!vendor.getStatus().isLive()) {
            throw new BusinessException(VendorErrorCode.VENDOR_NOT_ACTIVE);
        }
        String number = accountNumber.strip();
        if (!method.acceptsAccountNumber(number)) {
            throw BusinessException.invalidField("accountNumber", "INVALID_FORMAT", "is not valid for " + method);
        }
        if (method == PayoutMethod.BANK_TRANSFER && (bankName == null || bankName.isBlank())) {
            throw BusinessException.invalidField("bankName", "NotBlank", "is required for bank transfers");
        }
        accounts.findByVendorIdAndStatus(vendorId, PayoutAccountStatus.PENDING_VERIFICATION).ifPresent(pending -> {
            pending.supersede();
            accounts.flush();
        });

        PayoutAccount account = new PayoutAccount(vendorId, method, accountName.strip(),
                number.substring(number.length() - 4), blankToNull(bankName), blankToNull(bankBranch), CurrentUser.require().id());
        account.sealAccountNumber(encryptor.encrypt(number, account.encryptionContext()));
        accounts.save(account);
        audit.record("PAYOUT_ACCOUNT_SUBMITTED", "VENDOR", vendorId,
                Map.of("accountId", account.getId().toString(), "method", method.name(), "last4", account.getAccountNumberLast4()));
        return account;
    }

    @Transactional(readOnly = true)
    public List<PayoutAccount> listForMember(UUID vendorId) {
        access.require(vendorId, VendorPermission.MANAGE_PAYOUTS);
        return accounts.findByVendorIdOrderByCreatedAtDesc(vendorId);
    }

    @Transactional(readOnly = true)
    public List<PayoutAccount> listForStaff(UUID vendorId) {
        requireVendor(vendorId);
        return accounts.findByVendorIdOrderByCreatedAtDesc(vendorId);
    }

    /** The full account number, for finance to compare with the bank. Every reveal is audited. */
    @Transactional
    public String reveal(UUID vendorId, UUID accountId) {
        access.requireNotMember(vendorId, CurrentUser.require().id());
        PayoutAccount account = find(vendorId, accountId);
        audit.record("PAYOUT_ACCOUNT_REVEALED", "VENDOR", vendorId, Map.of("accountId", accountId.toString()));
        return encryptor.decrypt(account.accountNumberCiphertext(), account.encryptionContext());
    }

    /** Makes the account the one payouts go to; the previously verified account is superseded. */
    @Transactional
    public PayoutAccount verify(UUID vendorId, UUID accountId) {
        UUID reviewer = CurrentUser.require().id();
        access.requireNotMember(vendorId, reviewer);
        PayoutAccount account = find(vendorId, accountId);
        if (account.getStatus() != PayoutAccountStatus.PENDING_VERIFICATION) {
            throw new BusinessException(VendorErrorCode.PAYOUT_ACCOUNT_NOT_PENDING);
        }
        accounts.findByVendorIdAndStatus(vendorId, PayoutAccountStatus.VERIFIED).ifPresent(previous -> {
            previous.supersede();
            // Flush first: the database allows only one verified account per vendor.
            accounts.flush();
        });
        account.verify(reviewer, clock.instant());
        audit.record("PAYOUT_ACCOUNT_VERIFIED", "VENDOR", vendorId, Map.of("accountId", accountId.toString()));
        return account;
    }

    @Transactional
    public PayoutAccount reject(UUID vendorId, UUID accountId, String reason) {
        UUID reviewer = CurrentUser.require().id();
        access.requireNotMember(vendorId, reviewer);
        PayoutAccount account = find(vendorId, accountId);
        account.reject(reviewer, reason, clock.instant());
        audit.record("PAYOUT_ACCOUNT_REJECTED", "VENDOR", vendorId, Map.of("accountId", accountId.toString(), "reason", reason));
        return account;
    }

    private PayoutAccount find(UUID vendorId, UUID accountId) {
        requireVendor(vendorId);
        return accounts.findByIdAndVendorId(accountId, vendorId)
                .orElseThrow(() -> new BusinessException(VendorErrorCode.PAYOUT_ACCOUNT_NOT_FOUND));
    }

    private void requireVendor(UUID vendorId) {
        if (!vendors.existsById(vendorId)) {
            throw new BusinessException(VendorErrorCode.VENDOR_NOT_FOUND);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
