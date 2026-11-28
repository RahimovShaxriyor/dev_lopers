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
 * It also replaces any X-Client-Ip sent by the client with the address resolved here, so the services can log
 * the real client address (identity-service writes it into login_failed lines and the audit log).
 */
@Component
public class IpRateLimitWebFilter implements WebFilter, Ordered {

    public static final String CLIENT_IP = "X-Client-Ip";

    private final RateLimits rateLimits;

    public IpRateLimitWebFilter(RateLimits rateLimits) {
        this.rateLimits = rateLimits;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String clientIp = rateLimits.clientIp(exchange);
        ServerWebExchange withClientIp = exchange.mutate()
                .request(exchange.getRequest().mutate().headers(headers -> headers.set(CLIENT_IP, clientIp)).build())
                .build();
        if (!RateLimits.isApi(exchange)) {
            return chain.filter(withClientIp);
        }
        String bucket = RateLimits.isAuthApi(exchange) ? RateLimits.AUTH : RateLimits.IP;
        return rateLimits.check(withClientIp, bucket, clientIp, () -> chain.filter(withClientIp));
    }

    @Override
    public int getOrder() {
        return -200;
    }
}
