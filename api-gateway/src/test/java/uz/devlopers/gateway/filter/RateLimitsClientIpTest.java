package uz.devlopers.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import tools.jackson.databind.json.JsonMapper;
import uz.devlopers.gateway.exception.ProblemResponses;

/** Which address is used as the rate-limit key, directly and behind the nginx of the web site. */
class RateLimitsClientIpTest {

    private static final RateLimitProperties.Limit LIMIT = new RateLimitProperties.Limit(1, 1);

    private static final String NGINX = "172.20.0.5";

    private static RateLimits rateLimits(int trustedProxies) {
        return rateLimits(trustedProxies, List.of());
    }

    private static RateLimits rateLimits(int trustedProxies, List<String> trustedProxyHosts) {
        return new RateLimits(new RedisRateLimiter(1, 1),
                new RateLimitProperties(LIMIT, LIMIT, LIMIT, trustedProxies, trustedProxyHosts),
                new ProblemResponses(JsonMapper.builder().build()));
    }

    private static MockServerWebExchange request(String forwardedFor) {
        return request(NGINX, forwardedFor); // nginx container
    }

    private static MockServerWebExchange request(String peer, String forwardedFor) {
        MockServerHttpRequest.BaseBuilder<?> builder = MockServerHttpRequest.get("/api/events")
                .remoteAddress(new InetSocketAddress(peer, 50000));
        if (forwardedFor != null) {
            builder.header("X-Forwarded-For", forwardedFor);
        }
        return MockServerWebExchange.from(builder);
    }

    @Test
    void withoutTrustedProxiesTheTcpAddressIsUsedAndTheHeaderIgnored() {
        assertThat(rateLimits(0).clientIp(request("1.2.3.4"))).isEqualTo("172.20.0.5");
    }

    @Test
    void behindNginxTheVisitorAddressFromTheProxyIsUsed() {
        assertThat(rateLimits(1).clientIp(request("203.0.113.7"))).isEqualTo("203.0.113.7");
    }

    @Test
    void aFakedHeaderFromTheClientDoesNotWin() {
        // the client sent "6.6.6.6" itself; nginx appended (or set) the real address last
        assertThat(rateLimits(1).clientIp(request("6.6.6.6, 203.0.113.7"))).isEqualTo("203.0.113.7");
    }

    @Test
    void onlyTheTrustedProxyMaySetTheAddress() {
        RateLimits limits = rateLimits(1, List.of(NGINX, "unknown-host.invalid"));
        try {
            assertThat(limits.clientIp(request(NGINX, "203.0.113.7"))).isEqualTo("203.0.113.7");
            // straight to the gateway's published port: the header is ignored, the TCP address counts
            assertThat(limits.clientIp(request("172.20.0.1", "203.0.113.7"))).isEqualTo("172.20.0.1");
        } finally {
            limits.destroy();
        }
    }
}
