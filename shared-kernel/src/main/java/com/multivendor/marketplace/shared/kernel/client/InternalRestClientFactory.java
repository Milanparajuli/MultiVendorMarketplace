package com.multivendor.marketplace.shared.kernel.client;

import com.multivendor.marketplace.shared.kernel.web.TraceContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpClient;

/**
 * Creates clients for calling other services' internal APIs. Prefer {@link #createClient}: a declarative
 * HTTP interface ({@code @HttpExchange}, built into Spring, no Feign), backed by the same hardened {@link RestClient}. Every client sends this
 * service's token and the current correlation id, applies the configured timeouts, follows no redirects,
 * and turns error responses into {@link com.multivendor.marketplace.shared.kernel.error.BusinessException}s.
 */
public class InternalRestClientFactory {

    private final ServiceTokenProvider tokenProvider;
    private final InternalClientProperties properties;
    private final JsonMapper jsonMapper;

    public InternalRestClientFactory(ServiceTokenProvider tokenProvider, InternalClientProperties properties, JsonMapper jsonMapper) {
        this.tokenProvider = tokenProvider;
        this.properties = properties;
        this.jsonMapper = jsonMapper;
    }

    public RestClient create(String baseUrl) {
        return create(baseUrl, properties.readTimeout());
    }

    /** As {@link #create(String)}, waiting up to {@code readTimeout} for an answer (calls that do long work). */
    public RestClient create(String baseUrl, java.time.Duration readTimeout) {
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory(new InternalClientProperties(properties.tokenUri(), properties.clientId(),
                        properties.clientSecret(), properties.connectTimeout(), readTimeout)))
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .requestInterceptor(authenticationInterceptor())
                .defaultStatusHandler(HttpStatusCode::isError, new DownstreamErrorHandler(jsonMapper))
                .build();
    }

    /**
     * A typed client for an interface annotated with {@code @GetExchange}, {@code @PostExchange}, ... Calls go
     * through {@link #create}, so they carry the service token and correlation id, honour the timeouts, and
     * raise {@link com.multivendor.marketplace.shared.kernel.error.BusinessException} on error responses.
     */
    public <T> T createClient(String baseUrl, Class<T> type) {
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(create(baseUrl))).build().createClient(type);
    }

    public <T> T createClient(String baseUrl, Class<T> type, java.time.Duration readTimeout) {
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(create(baseUrl, readTimeout))).build().createClient(type);
    }

    public static JdkClientHttpRequestFactory requestFactory(InternalClientProperties properties) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(properties.readTimeout());
        return factory;
    }

    /** Adds the bearer token and correlation id; on a 401 refreshes the token once and retries. */
    private ClientHttpRequestInterceptor authenticationInterceptor() {
        return (request, body, execution) -> {
            String traceId = TraceContext.currentTraceId();
            if (traceId != null) {
                request.getHeaders().set(TraceContext.HEADER, traceId);
            }
            String tenant = com.multivendor.marketplace.shared.kernel.tenant.TenantContext.current();
            if (tenant != null) {
                request.getHeaders().set(com.multivendor.marketplace.shared.kernel.tenant.TenantContext.HEADER, tenant);
            }
            request.getHeaders().setBearerAuth(tokenProvider.getToken());
            ClientHttpResponse response = execution.execute(request, body);
            if (response.getStatusCode().value() != 401) {
                return response;
            }
            response.close();
            tokenProvider.invalidate();
            request.getHeaders().setBearerAuth(tokenProvider.getToken());
            return execution.execute(request, body);
        };
    }
}
