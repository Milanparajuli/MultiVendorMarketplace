package com.multivendor.marketplace.communication.channel;

import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.multivendor.marketplace.communication.config.CommunicationProperties;
import com.multivendor.marketplace.communication.mail.MailSettings;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/** Email through the configured SMTP server ({@code spring.mail.*}); Mailpit locally. */
@Component
public class SmtpMailGateway implements MailGateway {

    private final JavaMailSender sender;
    private final CommunicationProperties properties;

    private final MailSettings settings;

    public SmtpMailGateway(JavaMailSender sender, CommunicationProperties properties, MailSettings settings) {
        this.settings = settings;
        this.sender = sender;
        this.properties = properties;
    }

    @Override
    public void send(EmailMessage message) {
        try {
            // A marketplace sends only through its own account; only platform (super-admin) mail uses the service's server.
            var account = settings.account();
            if (account.isEmpty() && TenantContext.current() != null && !TenantContext.isPlatform()) {
                throw new DeliveryException("The marketplace has no mail server set up");
            }
            JavaMailSender through = account.map(MailSettings.Account::sender).orElse(sender);
            String from = account.map(MailSettings.Account::fromAddress).orElse(properties.mail().from());
            String fromName = account.map(MailSettings.Account::fromName).filter(n -> n != null && !n.isBlank()).orElse(message.fromName());
            MimeMessage mime = through.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mime, true, StandardCharsets.UTF_8.name());
            helper.setFrom(new InternetAddress(from, fromName, StandardCharsets.UTF_8.name()));
            helper.setTo(new InternetAddress(message.to(), message.toName(), StandardCharsets.UTF_8.name()));
            helper.setSubject(message.subject());
            helper.setText(message.text(), message.html());
            through.send(mime);
        } catch (MailException | MessagingException | UnsupportedEncodingException e) {
            throw new DeliveryException("The mail server did not accept the message: " + e.getClass().getSimpleName(), e);
        }
    }
}
