package com.multivendor.marketplace.communication.code;

import com.multivendor.marketplace.communication.channel.EmailLayout;
import com.multivendor.marketplace.communication.channel.EmailMessage;
import com.multivendor.marketplace.communication.mail.EmailTemplates;
import java.util.Map;

/** Code emails; their wording is the marketplace's template for the purpose. */
final class CodeEmails {

    private CodeEmails() {
    }

    static EmailMessage of(EmailTemplates templates, CodePurpose purpose, String email, String name, String marketplace,
                           String code, long minutes) {
        var wording = templates.render(purpose.name(), Map.of("name", name == null ? "" : name, "marketplace", marketplace,
                "minutes", Long.toString(minutes)));
        return EmailLayout.to(email, marketplace).name(name).code(code).build(wording.subject(), wording.paragraphs(), wording.footer());
    }
}
