package uz.devlopers.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import tools.jackson.databind.json.JsonMapper;
import uz.devlopers.gateway.exception.ProblemResponses;

/** Which address is used as the rate-limit key, directly and behind the nginx of the web site. */
class RateLimitsClientIpTest {

    private static final RateLimitProperties.Limit LIMIT = new RateLimitProperties.Limit(1, 1);

    private static RateLimits rateLimits(int trustedProxies) {
        return new RateLimits(new RedisRateLimiter(1, 1),
                new RateLimitProperties(LIMIT, LIMIT, LIMIT, trustedProxies),
                new ProblemResponses(JsonMapper.builder().build()));
    }

    private static MockServerWebExchange request(String forwardedFor) {
        MockServerHttpRequest.BaseBuilder<?> builder = MockServerHttpRequest.get("/api/events")
                .remoteAddress(new InetSocketAddress("172.20.0.5", 50000)); // nginx container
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
}
