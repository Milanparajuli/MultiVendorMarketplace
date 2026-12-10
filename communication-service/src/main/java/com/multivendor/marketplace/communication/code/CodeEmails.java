package com.multivendor.marketplace.communication.code;

import com.multivendor.marketplace.communication.channel.EmailLayout;
import com.multivendor.marketplace.communication.channel.EmailMessage;
import java.util.List;

/** The wording of code emails. */
final class CodeEmails {

    private CodeEmails() {
    }

    static EmailMessage of(CodePurpose purpose, String email, String name, String marketplace, String code, long minutes) {
        return switch (purpose) {
            case EMAIL_VERIFICATION -> EmailLayout.build(email, name, marketplace, "Your verification code for " + marketplace,
                    List.of("Use this code to confirm your email address:"), code, null, null,
                    "The code expires in " + minutes + " minutes. If you did not create an account, you can ignore this email.");
            case PASSWORD_RESET -> EmailLayout.build(email, name, marketplace, "Reset your " + marketplace + " password",
                    List.of("Use this code to reset your password:"), code, null, null,
                    "The code expires in " + minutes + " minutes. If you did not ask to reset your password, ignore this email: "
                            + "your password stays the same.");
        };
    }
}
