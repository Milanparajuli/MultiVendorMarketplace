package com.multivendor.marketplace.communication.invitation;

import com.multivendor.marketplace.communication.mail.EmailTemplates;
import com.multivendor.marketplace.communication.mail.MailOutbox;
import com.multivendor.marketplace.communication.channel.EmailLayout;
import com.multivendor.marketplace.communication.config.Marketplaces;
import org.springframework.stereotype.Component;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Locale;

/**
 * Emails an invitation to join a store's team, through the encrypted outbox (the link carries a
 * secret that is never stored in plain form). The token goes after # in the link, so it never reaches a server log.
 */
@Component
public class InvitationEmails {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH).withZone(ZoneId.of("Asia/Kathmandu"));

    private final MailOutbox outbox;
    private final Marketplaces marketplaces;

    private final EmailTemplates templates;

    public InvitationEmails(MailOutbox outbox, Marketplaces marketplaces, EmailTemplates templates) {
        this.templates = templates;
        this.outbox = outbox;
        this.marketplaces = marketplaces;
    }

    public void storeTeam(String email, String storeName, String token, Instant expiresAt) {
        String marketplace = marketplaces.name();
        var wording = templates.render("STORE_INVITATION", Map.of("marketplace", marketplace, "storeName", storeName,
                "expiresOn", DATE.format(expiresAt)));
        var message = EmailLayout.to(email, marketplace)
                .button("Accept the invitation", marketplaces.url("/join-store#" + token))
                .build(wording.subject(), wording.paragraphs(), wording.footer());
        outbox.add(message, expiresAt);
    }
}
