package com.multivendor.marketplace.payment.attempt;

import com.multivendor.marketplace.payment.provider.CredentialStore;
import com.multivendor.marketplace.payment.provider.Credentials;
import com.multivendor.marketplace.payment.provider.EsewaGateway;
import com.multivendor.marketplace.payment.provider.KhaltiGateway;
import com.multivendor.marketplace.payment.provider.ProviderCheck;
import com.multivendor.marketplace.payment.provider.ProviderRejectedException;
import com.multivendor.marketplace.payment.provider.ProviderUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Asks the provider about an attempt (outside any transaction) and hands the answer to {@link Settlement}.
 * When the provider cannot be asked, nothing changes except the time of the next check.
 */
@Component
public class ProviderChecks {

    private static final Logger log = LoggerFactory.getLogger(ProviderChecks.class);

    private final PaymentAttemptRepository attempts;
    private final CredentialStore credentials;
    private final EsewaGateway esewa;
    private final KhaltiGateway khalti;
    private final Settlement settlement;

    public ProviderChecks(PaymentAttemptRepository attempts, CredentialStore credentials, EsewaGateway esewa, KhaltiGateway khalti,
                          Settlement settlement) {
        this.attempts = attempts;
        this.credentials = credentials;
        this.esewa = esewa;
        this.khalti = khalti;
        this.settlement = settlement;
    }

    /** The outcome of a check: the attempt as it is now, and whether the provider actually answered. */
    public record Checked(PaymentAttempt attempt, boolean answered) {
    }

    public Checked check(UUID attemptId, Settlement.Source source) {
        PaymentAttempt a = attempts.findById(attemptId).orElseThrow();
        Credentials c = credentials.byId(a.getCredentialId());
        try {
            return new Checked(settlement.apply(a.getId(), ask(a, c), source), true);
        } catch (ProviderUnavailableException ex) {
            log.info("Could not check payment {} with {}: {}", a.getId(), a.getProvider(), ex.getMessage());
            return new Checked(settlement.unreachable(a.getId(), null), false);
        } catch (ProviderRejectedException ex) {
            log.warn("{} refused the status check for payment {} ({})", a.getProvider(), a.getId(), ex.status());
            return new Checked(settlement.unreachable(a.getId(),
                    a.getProvider().displayName() + " refused the status check (" + ex.status() + "); check the merchant credentials."), false);
        }
    }

    /** Asks without applying, for decisions that must be made before anything is written. */
    ProviderCheck ask(PaymentAttempt a, Credentials c) {
        return switch (a.getProvider()) {
            case ESEWA -> esewa.status(c, a.getId(), a.getAmount());
            // Never started at Khalti (no pidx): nothing can have been paid.
            case KHALTI -> a.getProviderReference() == null ? ProviderCheck.of(ProviderCheck.Outcome.NOT_FOUND, "Not started")
                    : khalti.lookup(c, a.getProviderReference());
        };
    }

    Credentials credentialsOf(PaymentAttempt a) {
        return credentials.byId(a.getCredentialId());
    }
}
