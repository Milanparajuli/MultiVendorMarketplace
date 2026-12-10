package com.multivendor.marketplace.communication.channel;

/**
 * One email, ready to send. {@code text} and {@code html} say the same thing; html is built by {@link EmailLayout},
 * which escapes everything it is given.
 */
public record EmailMessage(String to, String toName, String fromName, String subject, String text, String html) {

    @Override
    public String toString() {
        return "EmailMessage[to=" + to + ", subject=" + subject + "]";   // never log the body: it may hold a code
    }
}
