package com.multivendor.marketplace.shared.kernel.api;

import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import com.multivendor.marketplace.shared.kernel.web.TraceContext;

import java.util.regex.Pattern;

/**
 * The single place where the wording rules for {@link ApiResponse#message()} are applied.
 *
 * <h2>Message rules (every service, every endpoint)</h2>
 * <ol>
 *   <li><b>Success</b> — {@code code = SUCCESS}. A short sentence naming what happened, subject first, past
 *       tense, ending with a period: "Vendor created.", "Stores loaded.", "Password changed."</li>
 *   <li><b>Validation</b> — HTTP 400, {@code code = VALIDATION_FAILED}, always the message
 *       "Please correct the highlighted fields and try again." Details go in {@code errors[]}: one entry per
 *       field, whose {@code message} is a lower-case fragment without a period that reads after the field
 *       name ("must not be blank"). Rejected values are never echoed.</li>
 *   <li><b>Business rule / client errors</b> — HTTP 4xx with a specific code. One or two sentences ending
 *       with a period, saying what is wrong and, when possible, what to do: "The vendor needs a verified
 *       payout account before approval."</li>
 *   <li><b>Timeouts</b> — HTTP 504, {@code code = GATEWAY_TIMEOUT}: "The server took too long to respond.
 *       Please try again in a few minutes." Unavailable dependencies — HTTP 503, {@code SERVICE_UNAVAILABLE}:
 *       "The service is temporarily unavailable. Please try again in a few minutes."</li>
 *   <li><b>Anything unexpected</b> — HTTP 500/502: always "Unable to proceed. Please try again or contact IT
 *       support at &lt;support email&gt; with reference &lt;traceId&gt;." whatever message the code supplied,
 *       so internal details can never reach the client.</li>
 * </ol>
 * Never put stack traces, SQL, class names, host names, ids of other users or secrets in a message.
 */
public final class ApiMessages {

    public static final String VALIDATION_FAILED = "Please correct the highlighted fields and try again.";
    public static final String DEFAULT_SUPPORT_EMAIL = "acc@xyz.com";

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static volatile String supportEmail = DEFAULT_SUPPORT_EMAIL;

    private ApiMessages() {
    }

    /** Set once at start-up from {@code mvm.support.contact-email}. */
    public static void configureSupportEmail(String email) {
        if (email == null || !EMAIL.matcher(email).matches()) {
            throw new IllegalStateException("mvm.support.contact-email must be a valid email address");
        }
        supportEmail = email;
    }

    public static String supportEmail() {
        return supportEmail;
    }

    /** The fallback for every unexpected failure. */
    public static String unableToProceed() {
        String traceId = TraceContext.currentTraceId();
        return "Unable to proceed. Please try again or contact IT support at " + supportEmail
                + (traceId == null ? "." : " with reference " + traceId + ".");
    }

    /** The message actually sent for an error: unexpected failures always get {@link #unableToProceed()}. */
    public static String forError(ErrorCode code, String message) {
        int status = code.httpStatus().value();
        if (status == 500 || status == 502) {
            return unableToProceed();
        }
        return message == null || message.isBlank() ? code.defaultMessage() : message;
    }
}
