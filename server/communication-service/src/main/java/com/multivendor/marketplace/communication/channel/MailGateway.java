package com.multivendor.marketplace.communication.channel;

/** Sends email. Throws {@link DeliveryException} when the message could not be handed to the mail server. */
public interface MailGateway {

    void send(EmailMessage message);
}
