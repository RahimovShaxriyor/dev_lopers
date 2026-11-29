package uz.devlopers.gateway.filter;

import java.util.List;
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
 * @param trustedProxyHosts host names or addresses of those proxies (compose: {@code web,caddy}). X-Forwarded-For is
 *                          read only from requests whose TCP address belongs to one of them, so a client that reaches
 *                          the gateway port directly cannot pick its own rate-limit key. Empty = every peer is
 *                          trusted (only when the gateway port is reachable by the proxy alone).
 */
@ConfigurationProperties("gateway.rate-limit")
public record RateLimitProperties(Limit auth, Limit ip, Limit user, int trustedProxies, List<String> trustedProxyHosts) {

    public RateLimitProperties {
        trustedProxyHosts = trustedProxyHosts == null ? List.of()
                : trustedProxyHosts.stream().map(String::strip).filter(host -> !host.isEmpty()).toList();
    }

    public record Limit(int replenishRate, int burstCapacity) {
    }
}
