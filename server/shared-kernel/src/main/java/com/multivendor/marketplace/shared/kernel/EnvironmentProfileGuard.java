package com.multivendor.marketplace.shared.kernel;

import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.Ordered;

import java.util.Arrays;
import java.util.List;

/**
 * Every service must run with exactly one environment profile: {@code local} (a developer machine), {@code development}, {@code uat} or {@code production}
 * ({@code test} in automated tests). Starting without one would silently mix settings meant for different
 * environments, so the service refuses to start instead.
 *
 * <p>Profile files per service: {@code application.yaml} holds what is true everywhere and requires every
 * environment-specific value with no default; {@code application-<profile>.yaml} supplies or tightens them.
 */
public class EnvironmentProfileGuard implements ApplicationListener<ApplicationEnvironmentPreparedEvent>, Ordered {

    public static final List<String> ENVIRONMENTS = List.of("local", "development", "uat", "production", "test");

    @Override
    public void onApplicationEvent(ApplicationEnvironmentPreparedEvent event) {
        List<String> active = Arrays.stream(event.getEnvironment().getActiveProfiles()).filter(ENVIRONMENTS::contains).toList();
        if (active.size() != 1) {
            throw new IllegalStateException("Activate exactly one environment profile out of " + ENVIRONMENTS
                    + " (SPRING_PROFILES_ACTIVE); active environment profiles: " + active);
        }
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
