package com.multivendor.marketplace.communication.channel;

import java.util.Map;

/** Sends one push notification to one device. */
public interface PushGateway {

    boolean enabled();

    /**
     * @return {@link PushResult#TOKEN_REJECTED} when the token is no longer valid (forget it); throws
     *         {@link DeliveryException} when worth retrying
     */
    PushResult send(String token, String title, String body, Map<String, String> data);

    enum PushResult { SENT, TOKEN_REJECTED }
}
