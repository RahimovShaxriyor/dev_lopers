package uz.devlopers.common.client;

import io.micrometer.observation.ObservationRegistry;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Creates a RestClient with explicit timeouts. Every service-to-service call must have timeouts.
 * With the application's {@link ObservationRegistry} every call is a span of the current trace: the called service gets
 * the W3C {@code traceparent} header, so one traceId follows a request through all services (and appears in their logs),
 * and the calls are measured ({@code http.client.requests} in /actuator/prometheus).
 */
public final class RestClients {

    private RestClients() {
    }

    /**
     * @param interceptors for example {@code ServiceTokenInterceptor}, which adds this service's own
     *                     access token to calls of other services' /internal/** endpoints
     */
    public static RestClient create(String baseUrl, Duration connectTimeout, Duration readTimeout,
                                    ObservationRegistry observationRegistry,
                                    ClientHttpRequestInterceptor... interceptors) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(readTimeout);
        RestClient.Builder builder = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory)
                .observationRegistry(observationRegistry);
        for (ClientHttpRequestInterceptor interceptor : interceptors) {
            builder.requestInterceptor(interceptor);
        }
        return builder.build();
    }
}
