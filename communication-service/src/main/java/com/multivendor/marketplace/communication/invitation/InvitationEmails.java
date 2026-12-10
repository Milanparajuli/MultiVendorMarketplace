package com.multivendor.marketplace.communication.invitation;

import com.multivendor.marketplace.communication.channel.EmailLayout;
import com.multivendor.marketplace.communication.channel.MailGateway;
import com.multivendor.marketplace.communication.config.Marketplaces;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Emails an invitation to join a store's team, at once (not through the notification queue: the link carries a
 * secret that must not be stored here). The token goes after # in the link, so it never reaches a server log.
 */
@Component
public class InvitationEmails {

    private static final Logger log = LoggerFactory.getLogger(InvitationEmails.class);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH).withZone(ZoneId.of("Asia/Kathmandu"));

    private final MailGateway mail;
    private final Marketplaces marketplaces;

    public InvitationEmails(MailGateway mail, Marketplaces marketplaces) {
        this.mail = mail;
        this.marketplaces = marketplaces;
    }

    public void storeTeam(String email, String storeName, String token, Instant expiresAt) {
        String marketplace = marketplaces.name();
        var message = EmailLayout.build(email, null, marketplace, storeName + " invited you to join their team on " + marketplace,
                List.of(storeName + " would like you to help run their store on " + marketplace + ".",
                        "Open the link, then sign in or create an account with this email address to accept."),
                null, "Accept the invitation", marketplaces.url("/join-store#" + token),
                "The invitation expires on " + DATE.format(expiresAt) + ". If you were not expecting it, you can ignore this email.");
        try {
            mail.send(message);
        } catch (RuntimeException e) {
            log.warn("Could not email a store team invitation: {}", e.getMessage());
            throw new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE);
        }
    }
}
