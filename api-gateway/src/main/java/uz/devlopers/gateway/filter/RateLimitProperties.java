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
 */
@ConfigurationProperties("gateway.rate-limit")
public record RateLimitProperties(Limit auth, Limit ip, Limit user) {

    public record Limit(int replenishRate, int burstCapacity) {
    }
}
