package com.multivendor.marketplace.payment.manual;

import com.multivendor.marketplace.payment.qr.QrCodes;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** The marketplace's bank account and QR for customers who pay outside a provider's API. Set by an ADMIN; audited. */
@Service
public class Instructions {

    private final PaymentInstructionsRepository repo;
    private final QrCodes qrCodes;
    private final TenantEntitlements entitlements;
    private final AuditTrail audit;
    private final Clock clock;

    public Instructions(PaymentInstructionsRepository repo, QrCodes qrCodes,
                        TenantEntitlements entitlements, AuditTrail audit, Clock clock) {
        this.repo = repo;
        this.qrCodes = qrCodes;
        this.entitlements = entitlements;
        this.audit = audit;
        this.clock = clock;
    }

    public record Details(String accountName, String bankName, String accountNumber, String branch, String qrImageUrl, String note) {
    }

    /** Everything set up, whether or not the plan offers it now (for the admin). */
    @Transactional(readOnly = true)
    public List<PaymentInstructions> all() {
        return repo.findAll();
    }

    /** What customers can use now: set up, offered by the marketplace's plan, and for QR at least one code switched on. */
    @Transactional(readOnly = true)
    public List<PaymentInstructions> offered() {
        boolean qr = !qrCodes.active().isEmpty();
        return Arrays.stream(ManualMethod.values()).filter(ManualMethod::customerReported).filter(m -> entitlements.has(m.feature()))
                .filter(m -> m != ManualMethod.QR || qr)
                .map(repo::findById).flatMap(java.util.Optional::stream).toList();
    }

    @Transactional
    public PaymentInstructions save(ManualMethod method, Details d) {
        if (!method.customerReported()) {
            throw BusinessException.invalidField("method", "Pattern", "must be BANK_TRANSFER or QR");
        }
        if (method == ManualMethod.BANK_TRANSFER && (blank(d.bankName()) || blank(d.accountNumber()))) {
            throw BusinessException.invalidField(blank(d.bankName()) ? "bankName" : "accountNumber", "NotBlank", "is required for bank transfers");
        }
        PaymentInstructions p = repo.findById(method).orElseGet(() -> new PaymentInstructions(method, clock.instant()));
        p.update(d.accountName(), d.bankName(), d.accountNumber(), d.branch(), d.qrImageUrl(), d.note(), CurrentUser.require().id(), clock.instant());
        PaymentInstructions saved = repo.save(p);
        audit.record("PAYMENT_INSTRUCTIONS_SAVED", "PAYMENT_INSTRUCTIONS", method.name(),
                Map.of("accountName", d.accountName(), "accountNumber", String.valueOf(d.accountNumber()), "qrImageUrl", String.valueOf(d.qrImageUrl())));
        return saved;
    }

    /** Stops offering the method. Payments already reported are still verified. */
    @Transactional
    public void remove(ManualMethod method) {
        if (repo.existsById(method)) {
            repo.deleteById(method);
            audit.record("PAYMENT_INSTRUCTIONS_REMOVED", "PAYMENT_INSTRUCTIONS", method.name(), Map.of());
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
