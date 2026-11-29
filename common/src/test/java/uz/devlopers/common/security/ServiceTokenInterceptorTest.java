package uz.devlopers.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import io.micrometer.observation.ObservationRegistry;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import uz.devlopers.common.client.RestClients;

/** A fake identity-service and a fake target service on one local HTTP server. */
class ServiceTokenInterceptorTest {

    private HttpServer server;
    private final AtomicInteger issuedTokens = new AtomicInteger();
    private final List<String> seenAuthorization = new CopyOnWriteArrayList<>();
    /** The target answers 401 to this token once (as if it expired). */
    private volatile String rejectedToken = "";

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/auth/token", exchange -> {
            String body = "{\"accessToken\":\"token-" + issuedTokens.incrementAndGet() + "\",\"expiresIn\":300}";
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.createContext("/internal/target", exchange -> {
            String authorization = exchange.getRequestHeaders().getFirst("Authorization");
            seenAuthorization.add(authorization);
            int status = ("Bearer " + rejectedToken).equals(authorization) ? 401 : 204;
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void tokenIsCachedAndRenewedAfter401() {
        RestClient client = client(new ServiceTokenProvider(
                RestClients.create(baseUrl(), Duration.ofSeconds(1), Duration.ofSeconds(1), ObservationRegistry.NOOP),
                "booking-service", "secret", Clock.systemUTC()));

        call(client);
        call(client);
        assertThat(issuedTokens).hasValue(1);
        assertThat(seenAuthorization).containsExactly("Bearer token-1", "Bearer token-1");

        rejectedToken = "token-1";
        call(client);
        assertThat(issuedTokens).hasValue(2);
        assertThat(seenAuthorization).endsWith("Bearer token-1", "Bearer token-2");
    }

    @Test
    void identityServiceDownMeansResourceAccessException() {
        ServiceTokenProvider provider = new ServiceTokenProvider(
                RestClients.create("http://127.0.0.1:1", Duration.ofMillis(300), Duration.ofMillis(300), ObservationRegistry.NOOP),
                "booking-service", "secret", Clock.systemUTC());
        assertThatThrownBy(() -> call(client(provider))).isInstanceOf(ResourceAccessException.class);
    }

    @Test
    void afterAFailureCallsFailFastForAFewSeconds() {
        server.removeContext("/internal/auth/token");
        AtomicInteger tokenRequests = new AtomicInteger();
        server.createContext("/internal/auth/token", exchange -> {
            tokenRequests.incrementAndGet();
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        RestClient client = client(new ServiceTokenProvider(
                RestClients.create(baseUrl(), Duration.ofSeconds(1), Duration.ofSeconds(1), ObservationRegistry.NOOP),
                "booking-service", "secret", Clock.systemUTC()));

        assertThatThrownBy(() -> call(client)).isInstanceOf(ResourceAccessException.class);
        assertThatThrownBy(() -> call(client)).isInstanceOf(ResourceAccessException.class);
        assertThat(tokenRequests).hasValue(1);
        assertThat(seenAuthorization).isEmpty();
    }

    @Test
    void backOffStartsAfterTheFailedCallNotBeforeIt() {
        MutableClock clock = new MutableClock();
        server.removeContext("/internal/auth/token");
        AtomicInteger tokenRequests = new AtomicInteger();
        server.createContext("/internal/auth/token", exchange -> {
            tokenRequests.incrementAndGet();
            clock.advance(Duration.ofSeconds(6)); // a slow identity-service: longer than the 5 s back-off
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        RestClient client = client(new ServiceTokenProvider(
                RestClients.create(baseUrl(), Duration.ofSeconds(1), Duration.ofSeconds(1), ObservationRegistry.NOOP),
                "booking-service", "secret", clock));

        assertThatThrownBy(() -> call(client)).isInstanceOf(ResourceAccessException.class);
        assertThatThrownBy(() -> call(client)).isInstanceOf(ResourceAccessException.class);
        assertThat(tokenRequests).hasValue(1);
    }

    @Test
    void late401ForAnOldTokenDoesNotRemoveTheNewOne() {
        ServiceTokenProvider provider = new ServiceTokenProvider(
                RestClients.create(baseUrl(), Duration.ofSeconds(1), Duration.ofSeconds(1), ObservationRegistry.NOOP),
                "booking-service", "secret", Clock.systemUTC());
        String first = provider.token();
        provider.invalidate(first);
        String second = provider.token();
        provider.invalidate(first); // a 401 for the old token arrives late
        assertThat(provider.token()).isEqualTo(second);
        assertThat(issuedTokens).hasValue(2);
    }

    @Test
    void stillValidTokenIsUsedWhenIdentityServiceFails() {
        MutableClock clock = new MutableClock();
        RestClient client = client(new ServiceTokenProvider(
                RestClients.create(baseUrl(), Duration.ofSeconds(1), Duration.ofSeconds(1), ObservationRegistry.NOOP),
                "booking-service", "secret", clock));
        call(client); // token-1, valid 300 s, renewed after 240 s

        server.removeContext("/internal/auth/token");
        server.createContext("/internal/auth/token", exchange -> {
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        clock.advance(Duration.ofSeconds(250));
        call(client);
        assertThat(seenAuthorization).containsExactly("Bearer token-1", "Bearer token-1");
    }

    @Test
    void blankSecretFailsAtStartup() {
        assertThatThrownBy(() -> new ServiceTokenProvider(RestClient.create(), "booking-service", " ",
                Clock.systemUTC())).isInstanceOf(IllegalStateException.class);
    }

    private static final class MutableClock extends Clock {

        private volatile java.time.Instant now = java.time.Instant.now();

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public java.time.ZoneId getZone() {
            return java.time.ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public java.time.Instant instant() {
            return now;
        }
    }

    private RestClient client(ServiceTokenProvider provider) {
        return RestClients.create(baseUrl(), Duration.ofSeconds(1), Duration.ofSeconds(1), ObservationRegistry.NOOP,
                new ServiceTokenInterceptor(provider));
    }

    private static void call(RestClient client) {
        client.post().uri("/internal/target").retrieve().toBodilessEntity();
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }
}
