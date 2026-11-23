package uz.devlopers.gateway.filter;

import java.util.Optional;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Per-user limit for requests with a valid token (runs after Spring Security, so the user is known).
 * One user cannot get around the limit by using several IP addresses.
 */
@Component
public class UserRateLimitFilter implements GlobalFilter, Ordered {

    private final RateLimits rateLimits;

    public UserRateLimitFilter(RateLimits rateLimits) {
        this.rateLimits = rateLimits;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // check() completes empty, so the "no user" case must be decided BEFORE it (not with switchIfEmpty
        // after it): otherwise the chain would run twice and a rejected request would still be routed
        return exchange.getPrincipal()
                .filter(Authentication.class::isInstance)
                .map(principal -> Optional.of(principal.getName()))
                .defaultIfEmpty(Optional.empty())
                .flatMap(user -> user.isPresent()
                        ? rateLimits.check(exchange, RateLimits.USER, user.get(), () -> chain.filter(exchange))
                        : chain.filter(exchange));
    }

    /** Before the other filters: a rejected request does no work at all. */
    @Override
    public int getOrder() {
        return -100;
    }
}
