package com.multivendor.marketplace.vendor.payout;

import com.multivendor.marketplace.shared.persistence.BaseEntity;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.vendor.VendorErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Where a vendor's earnings are paid. The account number is stored encrypted (see FieldEncryptor) with only
 * its last four digits in clear. Accounts are never edited: a change is a new account that must be verified,
 * while the previous verified account stays in use until then.
 */
@Entity
@Table(name = "vendor_payout_accounts")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PayoutAccount extends BaseEntity {

    @Column(name = "vendor_id", nullable = false, updatable = false)
    private UUID vendorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false, updatable = false, length = 20)
    private PayoutMethod method;

    @Column(name = "account_name", nullable = false, updatable = false, length = 150)
    private String accountName;

    @Getter(AccessLevel.NONE)
    @Column(name = "account_number_encrypted", nullable = false, updatable = false, length = 512)
    private String accountNumberEncrypted;

    @Column(name = "account_number_last4", nullable = false, updatable = false, length = 4)
    private String accountNumberLast4;

    @Column(name = "bank_name", updatable = false, length = 150)
    private String bankName;

    @Column(name = "bank_branch", updatable = false, length = 150)
    private String bankBranch;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private PayoutAccountStatus status;

    @Column(name = "submitted_by", nullable = false, updatable = false)
    private UUID submittedBy;

    @Column(name = "reviewed_by")
    private UUID reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "rejection_reason", length = 1000)
    private String rejectionReason;

    public PayoutAccount(UUID vendorId, PayoutMethod method, String accountName, String accountNumberLast4,
                         String bankName, String bankBranch, UUID submittedBy) {
        this.vendorId = vendorId;
        this.method = method;
        this.accountName = accountName;
        this.accountNumberLast4 = accountNumberLast4;
        this.bankName = bankName;
        this.bankBranch = bankBranch;
        this.submittedBy = submittedBy;
        this.status = PayoutAccountStatus.PENDING_VERIFICATION;
    }

    /** Sets the ciphertext once; it is bound to this account's id so it cannot be moved to another row. */
    public void sealAccountNumber(String ciphertext) {
        if (accountNumberEncrypted != null) {
            throw new IllegalStateException("Account number already set");
        }
        accountNumberEncrypted = ciphertext;
    }

    public String accountNumberCiphertext() {
        return accountNumberEncrypted;
    }

    /** The context the ciphertext is bound to. */
    public String encryptionContext() {
        return "vendor_payout_accounts:" + getId();
    }

    public String maskedAccountNumber() {
        return "****" + accountNumberLast4;
    }

    public void verify(UUID reviewer, Instant now) {
        requirePending();
        status = PayoutAccountStatus.VERIFIED;
        reviewedBy = reviewer;
        reviewedAt = now;
    }

    public void reject(UUID reviewer, String reason, Instant now) {
        requirePending();
        status = PayoutAccountStatus.REJECTED;
        reviewedBy = reviewer;
        reviewedAt = now;
        rejectionReason = reason;
    }

    public void supersede() {
        status = PayoutAccountStatus.SUPERSEDED;
    }

    private void requirePending() {
        if (status != PayoutAccountStatus.PENDING_VERIFICATION) {
            throw new BusinessException(VendorErrorCode.PAYOUT_ACCOUNT_NOT_PENDING);
        }
    }
}
