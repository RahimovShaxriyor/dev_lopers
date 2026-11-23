package uz.devlopers.gateway.filter;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Token bucket limits ({@code gateway.rate-limit.*}): {@code replenishRate} requests per second on average,
 * up to {@code burstCapacity} at once. The values (and their defaults) are in application.yml.
 *
 * @param auth /api/auth/** per client IP (protects against password guessing)
 * @param ip   every other /api/** request per client IP, checked BEFORE the token: bad or random tokens
 *             are limited too
 * @param user requests of one logged-in user (from any IP)
 * @param trustedProxies how many proxies in front of the gateway add X-Forwarded-For (nginx of the web site = 1).
 *                       0 = use the TCP address. Never set it higher than the real number of proxies:
 *                       a client could then fake its IP with its own X-Forwarded-For header.
 */
@ConfigurationProperties("gateway.rate-limit")
public record RateLimitProperties(Limit auth, Limit ip, Limit user, int trustedProxies) {

    public record Limit(int replenishRate, int burstCapacity) {
    }
}
