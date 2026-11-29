package uz.devlopers.gateway.filter;

import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Correlation id of a request: X-Request-Id from the client (if it looks like an id: 1-64 of letters, digits,
 * '.', '_', '-'), otherwise a new UUID. It is passed to the service and returned in the response, also on errors of the
 * gateway itself (rate limit, bad token), because this filter runs first. Support can ask a user for this id and find the
 * request in the logs; the services' log lines also carry the traceId, which the gateway propagates (traceparent).
 */
@Component
public class RequestIdWebFilter implements WebFilter, Ordered {

    public static final String REQUEST_ID = "X-Request-Id";
    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String incoming = exchange.getRequest().getHeaders().getFirst(REQUEST_ID);
        String requestId = incoming != null && VALID.matcher(incoming).matches() ? incoming : UUID.randomUUID().toString();
        exchange.getResponse().getHeaders().set(REQUEST_ID, requestId);
        ServerWebExchange withId = exchange.mutate()
                .request(exchange.getRequest().mutate().headers(headers -> headers.set(REQUEST_ID, requestId)).build())
                .build();
        return chain.filter(withId);
    }

    /** Before the rate limit (-200) and Spring Security (-100). */
    @Override
    public int getOrder() {
        return -300;
    }
}
