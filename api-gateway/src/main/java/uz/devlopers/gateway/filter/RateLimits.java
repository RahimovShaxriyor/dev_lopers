package uz.devlopers.gateway.filter;

import java.net.InetSocketAddress;
import java.time.Clock;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.gateway.filter.ratelimit.RateLimiter;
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
 * traffic. The exception is /api/auth/** (password guessing): while Redis is down, that bucket falls back to an
 * in-memory limiter of this gateway instance with the same numbers ({@link LocalTokenBuckets}). Both are tested.
 */
@Component
@EnableConfigurationProperties(RateLimitProperties.class)
public class RateLimits implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(RateLimits.class);

    static final String AUTH = "auth";
    static final String IP = "ip";
    static final String USER = "user";

    private final RedisRateLimiter rateLimiter;
    private final ProblemResponses problems;
    private final RemoteAddressResolver addressResolver;
    private final RemoteAddressResolver tcpAddress = new RemoteAddressResolver() { };
    private final TrustedProxies trustedProxies;
    private final LocalTokenBuckets authFallback;

    public RateLimits(RedisRateLimiter rateLimiter, RateLimitProperties properties, ProblemResponses problems) {
        this.rateLimiter = rateLimiter;
        this.problems = problems;
        this.authFallback = new LocalTokenBuckets(properties.auth(), Clock.systemUTC());
        if (!rateLimiter.isIncludeHeaders()) {
            // the Redis failure is recognised by the "remaining" header; without it /api/auth/** would be unlimited
            throw new IllegalStateException("RedisRateLimiter headers must stay on (include-headers=true): "
                    + "the /api/auth/** fallback limit depends on them");
        }
        this.addressResolver = properties.trustedProxies() > 0
                ? XForwardedRemoteAddressResolver.maxTrustedIndex(properties.trustedProxies())
                : tcpAddress;
        this.trustedProxies = new TrustedProxies(properties.trustedProxyHosts());
        if (properties.trustedProxies() > 0 && trustedProxies.isEmpty()) {
            log.warn("gateway.rate-limit.trusted-proxy-hosts is empty: X-Forwarded-For is believed from every client. "
                    + "Set it to the proxy host names unless only the proxy can reach the gateway port.");
        }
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
            boolean allowed = response.isAllowed();
            if (AUTH.equals(bucket) && redisFailed(response, rateLimiter.getRemainingHeader())) {
                allowed = authFallback.tryAcquire(key);
            }
            if (allowed) {
                return next.get();
            }
            exchange.getResponse().getHeaders().set("Retry-After", "1");
            return problems.write(exchange, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                    "Too many requests, please slow down");
        });
    }

    /**
     * RedisRateLimiter answers "allowed, -1 tokens left" when it could not reach Redis (its fail-open path);
     * a real answer never has fewer than 0 tokens left.
     */
    private static boolean redisFailed(RateLimiter.Response response, String remainingHeader) {
        return "-1".equals(response.getHeaders().get(remainingHeader));
    }

    /**
     * The client address: the TCP peer, or (behind our nginx, gateway.rate-limit.trusted-proxies=1) the address
     * that the proxy wrote into X-Forwarded-For. Without that, all visitors of the web site would share
     * nginx's address and one rate limit. X-Forwarded-For counts only on requests that come from a trusted proxy
     * (gateway.rate-limit.trusted-proxy-hosts); anyone else is known by the TCP address.
     */
    public String clientIp(ServerWebExchange exchange) {
        boolean fromTrustedProxy = trustedProxies.isEmpty()
                || trustedProxies.isTrusted(exchange.getRequest().getRemoteAddress());
        InetSocketAddress address = (fromTrustedProxy ? addressResolver : tcpAddress).resolve(exchange);
        if (address == null) {
            return "unknown";
        }
        return address.getAddress() != null ? address.getAddress().getHostAddress() : address.getHostString();
    }

    @Override
    public void destroy() {
        trustedProxies.close();
    }

    private static RedisRateLimiter.Config toConfig(RateLimitProperties.Limit limit) {
        return new RedisRateLimiter.Config()
                .setReplenishRate(limit.replenishRate())
                .setBurstCapacity(limit.burstCapacity())
                .setRequestedTokens(1);
    }
}
