package uz.devlopers.common.security;

import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

/**
 * Adds "Authorization: Bearer &lt;service token&gt;" to calls to other services.
 * If the called service answers 401 (token expired or keys rotated), gets a new token and retries once.
 * If no token can be obtained, fails with {@link ResourceAccessException} - the clients already treat
 * it as "service unavailable" (503).
 */
public class ServiceTokenInterceptor implements ClientHttpRequestInterceptor {

    private static final Logger log = LoggerFactory.getLogger(ServiceTokenInterceptor.class);

    private final ServiceTokenProvider tokenProvider;

    public ServiceTokenInterceptor(ServiceTokenProvider tokenProvider) {
        this.tokenProvider = tokenProvider;
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        String sentToken = token();
        request.getHeaders().setBearerAuth(sentToken);
        ClientHttpResponse response = execution.execute(request, body);
        if (response.getStatusCode().value() != HttpStatus.UNAUTHORIZED.value()) {
            return response;
        }
        response.close();
        tokenProvider.invalidate(sentToken);
        request.getHeaders().setBearerAuth(token());
        return execution.execute(request, body);
    }

    private String token() {
        try {
            return tokenProvider.token();
        } catch (RestClientException | IllegalStateException e) {
            log.warn("Could not get a service token from identity-service: {}", e.getMessage());
            throw new ResourceAccessException("Could not get a service token from identity-service");
        }
    }
}
