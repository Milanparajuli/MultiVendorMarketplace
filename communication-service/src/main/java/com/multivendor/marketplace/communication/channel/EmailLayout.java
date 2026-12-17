package com.multivendor.marketplace.communication.channel;

import java.util.List;
import org.springframework.web.util.HtmlUtils;

/**
 * The one email layout: marketplace name, greeting, paragraphs, an optional button and a footer, as plain text and as
 * simple HTML. Every value is escaped: reasons written by staff or customers end up here.
 */
public final class EmailLayout {

    private final String to;
    private final String marketplace;
    private String toName;
    private String code;
    private String buttonLabel;
    private String buttonUrl;

    private EmailLayout(String to, String marketplace) {
        this.to = to;
        this.marketplace = marketplace;
    }

    /** Every email starts here; then set what it has and call {@link #build}. What is left out, or null, is not shown. */
    public static EmailLayout to(String to, String marketplace) {
        return new EmailLayout(to, marketplace);
    }

    /** Greets the recipient by name. */
    public EmailLayout name(String toName) {
        this.toName = toName;
        return this;
    }

    /** Shown large on its own line (one-time codes). */
    public EmailLayout code(String code) {
        this.code = code;
        return this;
    }

    /** @param url absolute https/http URL; without one there is no button */
    public EmailLayout button(String label, String url) {
        this.buttonLabel = label;
        this.buttonUrl = url;
        return this;
    }

    public EmailMessage build(String subject, List<String> paragraphs, String footer) {
        String greeting = toName == null || toName.isBlank() ? "Hello," : "Hello " + toName + ",";
        StringBuilder text = new StringBuilder(greeting).append("\n\n");
        StringBuilder html = new StringBuilder("""
                <div style="font-family:Arial,Helvetica,sans-serif;max-width:560px;margin:0 auto;padding:24px;color:#1f2937">
                <p style="font-size:18px;font-weight:bold;margin:0 0 24px">""").append(e(marketplace)).append("</p>")
                .append("<p>").append(e(greeting)).append("</p>");
        for (String paragraph : paragraphs) {
            text.append(paragraph).append("\n\n");
            html.append("<p style=\"line-height:1.5\">").append(e(paragraph)).append("</p>");
        }
        if (code != null) {
            text.append("    ").append(code).append("\n\n");
            html.append("<p style=\"font-size:28px;font-weight:bold;letter-spacing:6px;margin:24px 0\">").append(e(code)).append("</p>");
        }
        if (buttonUrl != null) {
            text.append(buttonLabel).append(": ").append(buttonUrl).append("\n\n");
            html.append("<p style=\"margin:24px 0\"><a href=\"").append(e(buttonUrl))
                    .append("\" style=\"background:#2563eb;color:#ffffff;padding:12px 20px;border-radius:8px;text-decoration:none\">")
                    .append(e(buttonLabel)).append("</a></p>");
        }
        text.append("— ").append(marketplace).append("\n").append(footer).append("\n");
        html.append("<p style=\"color:#6b7280;font-size:12px;margin-top:32px\">").append(e(footer)).append("</p></div>");
        return new EmailMessage(to, toName, marketplace, subject, text.toString(), html.toString());
    }

    private static String e(String value) {
        return HtmlUtils.htmlEscape(value == null ? "" : value);
    }
}
