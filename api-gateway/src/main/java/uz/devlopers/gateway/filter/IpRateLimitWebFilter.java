package uz.devlopers.gateway.filter;

import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Per-IP limit for every /api/** request. It runs before Spring Security (order -100), so requests with
 * a bad token are counted too: nobody can send unlimited requests just by sending garbage tokens.
 * /api/auth/** has its own, stricter bucket.
 */
@Component
public class IpRateLimitWebFilter implements WebFilter, Ordered {

    private final RateLimits rateLimits;

    public IpRateLimitWebFilter(RateLimits rateLimits) {
        this.rateLimits = rateLimits;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (!RateLimits.isApi(exchange)) {
            return chain.filter(exchange);
        }
        String bucket = RateLimits.isAuthApi(exchange) ? RateLimits.AUTH : RateLimits.IP;
        return rateLimits.check(exchange, bucket, rateLimits.clientIp(exchange), () -> chain.filter(exchange));
    }

    @Override
    public int getOrder() {
        return -200;
    }
}
