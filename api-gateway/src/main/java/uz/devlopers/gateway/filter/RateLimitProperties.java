package uz.devlopers.gateway.filter;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Token bucket limits ({@code gateway.rate-limit.*}): {@code replenishRate} requests per second on average,
 * up to {@code burstCapacity} at once.
 *
 * @param auth for /api/auth/** per IP address (protects against password guessing)
 * @param api  for all other routes per user (or per IP address for anonymous requests)
 */
@ConfigurationProperties("gateway.rate-limit")
public record RateLimitProperties(@DefaultValue Limit auth, @DefaultValue Limit api) {

    public record Limit(@DefaultValue("2") int replenishRate, @DefaultValue("20") int burstCapacity) {
    }
}
