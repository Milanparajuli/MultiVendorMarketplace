package com.multivendor.marketplace.communication.client;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

/** A user's push tokens, and forgetting rejected ones. device-service scope {@code devices.push-tokens}. */
@HttpExchange("/internal/v1/devices/push-tokens")
public interface DevicePushClient {

    @GetExchange
    ApiResponse<List<PushTarget>> forUser(@RequestParam UUID userId);

    @PostExchange("/forget")
    ApiResponse<Void> forget(@RequestBody ForgetRequest body);

    record PushTarget(UUID deviceId, String platform, String token) {
    }

    record ForgetRequest(String token) {
    }
}
