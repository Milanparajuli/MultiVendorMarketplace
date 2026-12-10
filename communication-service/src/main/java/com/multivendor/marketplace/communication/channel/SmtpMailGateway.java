package com.multivendor.marketplace.communication.channel;

import com.multivendor.marketplace.communication.config.CommunicationProperties;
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

    public SmtpMailGateway(JavaMailSender sender, CommunicationProperties properties) {
        this.sender = sender;
        this.properties = properties;
    }

    @Override
    public void send(EmailMessage message) {
        try {
            MimeMessage mime = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mime, true, StandardCharsets.UTF_8.name());
            helper.setFrom(new InternetAddress(properties.mail().from(), message.fromName(), StandardCharsets.UTF_8.name()));
            helper.setTo(new InternetAddress(message.to(), message.toName(), StandardCharsets.UTF_8.name()));
            helper.setSubject(message.subject());
            helper.setText(message.text(), message.html());
            sender.send(mime);
        } catch (MailException | MessagingException | UnsupportedEncodingException e) {
            throw new DeliveryException("The mail server did not accept the message: " + e.getClass().getSimpleName(), e);
        }
    }
}
