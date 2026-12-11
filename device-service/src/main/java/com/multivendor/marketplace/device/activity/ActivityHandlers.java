package com.multivendor.marketplace.device.activity;

import com.multivendor.marketplace.shared.persistence.event.EventHandler;
import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.function.Consumer;

/** The auth-service events this service receives. */
@Configuration(proxyBeanMethods = false)
public class ActivityHandlers {

    @Bean
    EventHandler signedInHandler(ActivityRecorder recorder) {
        return handler("auth.signed-in", recorder::signedIn);
    }

    @Bean
    EventHandler signInFailedHandler(ActivityRecorder recorder) {
        return handler("auth.sign-in-failed", recorder::signInFailed);
    }

    @Bean
    EventHandler sessionRefreshedHandler(ActivityRecorder recorder) {
        return handler("auth.session-refreshed", recorder::sessionRefreshed);
    }

    @Bean
    EventHandler signedOutHandler(ActivityRecorder recorder) {
        return handler("auth.signed-out", recorder::signedOut);
    }

    @Bean
    EventHandler accountDeletedHandler(ActivityRecorder recorder) {
        return handler("auth.account-deleted", recorder::accountDeleted);
    }

    private static EventHandler handler(String type, Consumer<EventEnvelope> action) {
        return new EventHandler() {
            @Override
            public String eventType() {
                return type;
            }

            @Override
            public String source() {
                return "auth-service";
            }

            @Override
            public void handle(EventEnvelope event) {
                action.accept(event);
            }
        };
    }
}
