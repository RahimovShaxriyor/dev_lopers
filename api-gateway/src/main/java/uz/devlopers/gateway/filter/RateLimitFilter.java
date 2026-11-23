package uz.devlopers.gateway.filter;

import java.net.InetSocketAddress;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import uz.devlopers.gateway.exception.ProblemResponses;

/**
 * Rate limiting with Spring Cloud Gateway's {@link RedisRateLimiter} (token bucket in Redis, so the limit
 * is shared by all gateway instances). Two buckets:
 * <ul>
 *   <li>"auth" - /api/auth/** per client IP;</li>
 *   <li>"api" - everything else per user id from the token, or per IP for anonymous requests.</li>
 * </ul>
 * Over the limit: 429 with code RATE_LIMITED. If Redis is down, RedisRateLimiter lets requests through
 * (fail-open): a Redis problem must not stop all traffic. This is tested.
 * <p>
 * The IP is the TCP peer address. Behind a load balancer it would be the balancer's address; then the
 * X-Forwarded-For header of the trusted proxy must be used instead.
 */
@Component
@EnableConfigurationProperties(RateLimitProperties.class)
public class RateLimitFilter implements GlobalFilter, Ordered {

    static final String AUTH_BUCKET = "auth";
    static final String API_BUCKET = "api";

    private final RedisRateLimiter rateLimiter;
    private final ProblemResponses problems;

    public RateLimitFilter(RedisRateLimiter rateLimiter, RateLimitProperties properties, ProblemResponses problems) {
        this.rateLimiter = rateLimiter;
        this.problems = problems;
        rateLimiter.getConfig().put(AUTH_BUCKET, toConfig(properties.auth()));
        rateLimiter.getConfig().put(API_BUCKET, toConfig(properties.api()));
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        boolean auth = exchange.getRequest().getPath().value().startsWith("/api/auth/");
        String bucket = auth ? AUTH_BUCKET : API_BUCKET;
        return clientKey(exchange, auth)
                .flatMap(key -> rateLimiter.isAllowed(bucket, bucket + ":" + key))
                .flatMap(response -> {
                    response.getHeaders().forEach((name, value) -> exchange.getResponse().getHeaders().set(name, value));
                    if (response.isAllowed()) {
                        return chain.filter(exchange);
                    }
                    exchange.getResponse().getHeaders().set("Retry-After", "1");
                    return problems.write(exchange, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                            "Too many requests, please slow down");
                });
    }

    private static Mono<String> clientKey(ServerWebExchange exchange, boolean byIp) {
        Mono<String> ip = Mono.fromSupplier(() -> "ip:" + clientIp(exchange));
        if (byIp) {
            return ip;
        }
        return exchange.getPrincipal()
                .filter(Authentication.class::isInstance)
                .map(principal -> "user:" + principal.getName())
                .switchIfEmpty(ip);
    }

    private static String clientIp(ServerWebExchange exchange) {
        InetSocketAddress address = exchange.getRequest().getRemoteAddress();
        return address != null && address.getAddress() != null ? address.getAddress().getHostAddress() : "unknown";
    }

    private static RedisRateLimiter.Config toConfig(RateLimitProperties.Limit limit) {
        return new RedisRateLimiter.Config()
                .setReplenishRate(limit.replenishRate())
                .setBurstCapacity(limit.burstCapacity())
                .setRequestedTokens(1);
    }

    /** Before the other filters: a rejected request does no work at all. */
    @Override
    public int getOrder() {
        return -100;
    }
}
