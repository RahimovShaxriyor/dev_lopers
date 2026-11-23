package uz.devlopers.gateway.filter;

import java.net.InetSocketAddress;
import java.util.function.Supplier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.cloud.gateway.support.ipresolver.RemoteAddressResolver;
import org.springframework.cloud.gateway.support.ipresolver.XForwardedRemoteAddressResolver;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import reactor.core.publisher.Mono;
import uz.devlopers.gateway.exception.ProblemResponses;

/**
 * Rate limiting with Spring Cloud Gateway's {@link RedisRateLimiter} (token bucket in Redis, so the limit
 * is shared by all gateway instances). Over the limit: 429 with code RATE_LIMITED and Retry-After.
 * If Redis is down, RedisRateLimiter lets requests through (fail-open): a Redis problem must not stop all
 * traffic. This is tested.
 */
@Component
@EnableConfigurationProperties(RateLimitProperties.class)
public class RateLimits {

    static final String AUTH = "auth";
    static final String IP = "ip";
    static final String USER = "user";

    private final RedisRateLimiter rateLimiter;
    private final ProblemResponses problems;
    private final RemoteAddressResolver addressResolver;

    public RateLimits(RedisRateLimiter rateLimiter, RateLimitProperties properties, ProblemResponses problems) {
        this.rateLimiter = rateLimiter;
        this.problems = problems;
        this.addressResolver = properties.trustedProxies() > 0
                ? XForwardedRemoteAddressResolver.maxTrustedIndex(properties.trustedProxies())
                : new RemoteAddressResolver() { };
        rateLimiter.getConfig().put(AUTH, toConfig(properties.auth()));
        rateLimiter.getConfig().put(IP, toConfig(properties.ip()));
        rateLimiter.getConfig().put(USER, toConfig(properties.user()));
    }

    /** Paths are compared like the routes and security rules do it: decoded ("/api/%61uth" is "/api/auth"). */
    private static final PathPattern API = PathPatternParser.defaultInstance.parse("/api/**");
    private static final PathPattern AUTH_API = PathPatternParser.defaultInstance.parse("/api/auth/**");

    public static boolean isApi(ServerWebExchange exchange) {
        return API.matches(exchange.getRequest().getPath().pathWithinApplication());
    }

    public static boolean isAuthApi(ServerWebExchange exchange) {
        return AUTH_API.matches(exchange.getRequest().getPath().pathWithinApplication());
    }

    /** Runs {@code next} if the bucket of this key has a token, otherwise answers 429. */
    public Mono<Void> check(ServerWebExchange exchange, String bucket, String key, Supplier<Mono<Void>> next) {
        return rateLimiter.isAllowed(bucket, bucket + ":" + key).flatMap(response -> {
            response.getHeaders().forEach((name, value) -> exchange.getResponse().getHeaders().set(name, value));
            if (response.isAllowed()) {
                return next.get();
            }
            exchange.getResponse().getHeaders().set("Retry-After", "1");
            return problems.write(exchange, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                    "Too many requests, please slow down");
        });
    }

    /**
     * The client address: the TCP peer, or (behind our nginx, gateway.rate-limit.trusted-proxies=1) the address
     * that the proxy wrote into X-Forwarded-For. Without that, all visitors of the web site would share
     * nginx's address and one rate limit.
     */
    public String clientIp(ServerWebExchange exchange) {
        InetSocketAddress address = addressResolver.resolve(exchange);
        if (address == null) {
            return "unknown";
        }
        return address.getAddress() != null ? address.getAddress().getHostAddress() : address.getHostString();
    }

    private static RedisRateLimiter.Config toConfig(RateLimitProperties.Limit limit) {
        return new RedisRateLimiter.Config()
                .setReplenishRate(limit.replenishRate())
                .setBurstCapacity(limit.burstCapacity())
                .setRequestedTokens(1);
    }
}
