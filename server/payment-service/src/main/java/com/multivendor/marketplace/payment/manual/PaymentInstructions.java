package com.multivendor.marketplace.payment.manual;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/** Where customers send a bank transfer, or the QR they scan. One per method; shown to customers. */
@Entity
@Table(name = "payment_instructions")
public class PaymentInstructions {

    @Id
    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false, updatable = false)
    private ManualMethod method;
    @Column(name = "account_name", nullable = false)
    private String accountName;
    @Column(name = "bank_name")
    private String bankName;
    @Column(name = "account_number")
    private String accountNumber;
    @Column(name = "branch")
    private String branch;
    @Column(name = "qr_image_url")
    private String qrImageUrl;
    @Column(name = "note")
    private String note;
    @Column(name = "updated_by", nullable = false)
    private UUID updatedBy;
    @Column(name = "created_at", nullable = false, updatable = false)
    private java.time.Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private java.time.Instant updatedAt;
    @jakarta.persistence.Version
    @Column(name = "version", nullable = false)
    private long version;

    protected PaymentInstructions() {
    }

    PaymentInstructions(ManualMethod method, java.time.Instant now) {
        this.method = method;
        this.createdAt = now;
    }

    void update(String accountName, String bankName, String accountNumber, String branch, String qrImageUrl, String note, UUID by,
                java.time.Instant now) {
        this.accountName = accountName;
        this.bankName = bankName;
        this.accountNumber = accountNumber;
        this.branch = branch;
        this.qrImageUrl = qrImageUrl;
        this.note = note;
        this.updatedBy = by;
        this.updatedAt = now;
    }

    public ManualMethod getMethod() { return method; }
    public String getAccountName() { return accountName; }
    public String getBankName() { return bankName; }
    public String getAccountNumber() { return accountNumber; }
    public String getBranch() { return branch; }
    public String getQrImageUrl() { return qrImageUrl; }
    public String getNote() { return note; }
    public UUID getUpdatedBy() { return updatedBy; }
    public java.time.Instant getUpdatedAt() { return updatedAt; }

}
