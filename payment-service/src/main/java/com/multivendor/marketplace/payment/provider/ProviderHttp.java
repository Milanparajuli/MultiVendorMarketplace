package com.multivendor.marketplace.payment.provider;

import com.multivendor.marketplace.payment.config.PaymentProperties;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;

/** The HTTP client for provider calls: short timeouts, no redirects, no automatic retries. */
@Component
public class ProviderHttp {

    private final RestClient client;

    public ProviderHttp(PaymentProperties properties) {
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(properties.readTimeout());
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    /** A response read in full: status and body (possibly empty), whatever the status. */
    public record Reply(int status, String body) {
        public boolean ok() {
            return status >= 200 && status < 300;
        }
    }

    public RestClient client() {
        return client;
    }
}
