package uz.devlopers.gateway;

import com.nimbusds.jose.jwk.RSAKey;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import org.junit.jupiter.api.AfterAll;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * A tiny in-process HTTP server plays event-service, booking-service and the JWKS endpoint of
 * identity-service; Redis runs in Docker. Other services point to a closed port, so the gateway's own
 * "service unavailable" error can be checked.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "gateway.rate-limit.auth.replenish-rate=1",
        "gateway.rate-limit.auth.burst-capacity=3",
        "gateway.rate-limit.user.replenish-rate=1",
        "gateway.rate-limit.user.burst-capacity=3"
})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@AutoConfigureWebTestClient
@Testcontainers
class ApiGatewayRoutingTest {

    @Container
    @ServiceConnection(name = "redis")
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    private static HttpServer fakeServices;
    private static final AtomicInteger JWKS_DOWNLOADS = new AtomicInteger();
    private static final java.util.Map<String, AtomicInteger> BOOKING_HITS = new java.util.concurrent.ConcurrentHashMap<>();

    @Autowired
    private WebTestClient webTestClient;

    @BeforeAll
    static void startFakeServices() throws IOException {
        fakeServices = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        fakeServices.createContext("/.well-known/jwks.json", exchange -> {
            JWKS_DOWNLOADS.incrementAndGet();
            send(exchange, 200, TestTokens.jwks());
        });
        fakeServices.createContext("/api/auth", exchange -> send(exchange, 200, "{" + seenHeaders(exchange) + "}"));
        fakeServices.createContext("/api/admin/audit", exchange -> send(exchange, 200, "{" + seenHeaders(exchange) + "}"));
        fakeServices.createContext("/api/users", exchange -> send(exchange, 200, "{" + seenHeaders(exchange) + "}"));
        fakeServices.createContext("/api/events", exchange -> {
            boolean found = exchange.getRequestURI().getPath().equals("/api/events/1");
            send(exchange, found ? 200 : 404, found
                    ? "{\"id\":1,\"title\":\"Jazz\"," + seenHeaders(exchange) + "}"
                    : "{\"status\":404,\"code\":\"EVENT_NOT_FOUND\"}");
        });
        fakeServices.createContext("/v3/api-docs", exchange -> send(exchange, 200, "{\"openapi\":\"3.1.0\"}"));
        fakeServices.createContext("/api/bookings", exchange -> {
            String user = String.valueOf(exchange.getRequestHeaders().getFirst("X-User-Id"));
            BOOKING_HITS.computeIfAbsent(user, key -> new AtomicInteger()).incrementAndGet();
            send(exchange, 200, "{" + seenHeaders(exchange) + "}");
        });
        fakeServices.start();
    }

    @AfterAll
    static void stopFakeServices() {
        fakeServices.stop(0);
    }

    @DynamicPropertySource
    static void serviceUrls(DynamicPropertyRegistry registry) throws IOException {
        String fake = "http://localhost:" + fakeServices.getAddress().getPort();
        registry.add("EVENT_SERVICE_URL", () -> fake);
        registry.add("BOOKING_SERVICE_URL", () -> fake);
        registry.add("JWT_JWK_SET_URI", () -> fake + "/.well-known/jwks.json");
        String closed = "http://localhost:" + closedPort();
        registry.add("SEAT_SERVICE_URL", () -> closed);
        registry.add("PAYMENT_SERVICE_URL", () -> closed);
        registry.add("TICKET_SERVICE_URL", () -> closed);
        registry.add("IDENTITY_SERVICE_URL", () -> fake);
    }

    // ---- routing and errors ----

    @Test
    void publicGetWorksWithoutTokenAndClientUserHeadersAreRemoved() {
        webTestClient.get().uri("/api/events/1").header("X-User-Id", "forged").header("X-User-Roles", "ADMIN")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.title").isEqualTo("Jazz")
                .jsonPath("$.seenUser").isEqualTo("null")
                .jsonPath("$.seenRoles").isEqualTo("null");
    }

    @Test
    void clientIpHeaderIsSetByTheGatewayNotByTheClient() {
        webTestClient.get().uri("/api/events/1").header("X-Client-Ip", "6.6.6.6")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.seenClientIp").isEqualTo("127.0.0.1");
    }

    @Test
    void requestIdIsPassedOnAndReturnedAndTheTraceContinuesInTheService() {
        webTestClient.get().uri("/api/events/1").header("X-Request-Id", "support-42")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-Request-Id", "support-42")
                .expectBody()
                .jsonPath("$.seenRequestId").isEqualTo("support-42")
                // W3C trace context: the service logs the same traceId as the gateway
                .jsonPath("$.seenTraceparent").value(value ->
                        org.assertj.core.api.Assertions.assertThat((String) value).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}"));
        // no id or an id that does not look like one: the gateway makes a new one, also for its own errors
        var generated = webTestClient.get().uri("/api/bookings/1").header("X-Request-Id", "bad id\twith spaces")
                .exchange()
                .expectStatus().isUnauthorized()
                .returnResult(String.class).getResponseHeaders().getFirst("X-Request-Id");
        org.assertj.core.api.Assertions.assertThat(generated).matches("[0-9a-f-]{36}");
    }

    @Test
    void userWhoMustChangeThePasswordReachesOnlyMeAndAuth() {
        // one token per request: the per-user limit of this test is a burst of 3
        java.util.function.IntFunction<String> token = i -> TestTokens.sign(TestTokens.KEY, claims -> claims
                .subject("first-admin-" + i).claim("roles", java.util.List.of("USER", "ADMIN"))
                .claim("pwd_change_required", true));
        webTestClient.get().uri("/api/admin/audit").header("Authorization", "Bearer " + token.apply(1)).exchange()
                .expectStatus().isForbidden()
                .expectBody().jsonPath("$.code").isEqualTo("PASSWORD_CHANGE_REQUIRED");
        webTestClient.get().uri("/api/bookings/1").header("Authorization", "Bearer " + token.apply(2)).exchange()
                .expectStatus().isForbidden();
        webTestClient.get().uri("/api/users/me").header("Authorization", "Bearer " + token.apply(3)).exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.seenUser").isEqualTo("first-admin-3");
        webTestClient.put().uri("/api/users/me").header("Authorization", "Bearer " + token.apply(4)).exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void auditLogIsRoutedToIdentityServiceAndNeedsAToken() {
        webTestClient.get().uri("/api/admin/audit").exchange().expectStatus().isUnauthorized();
        webTestClient.get().uri("/api/admin/audit?page=0")
                .header("Authorization", "Bearer " + TestTokens.user("admin-1", "USER", "ADMIN"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.seenUser").isEqualTo("admin-1");
        // only the audit log is routed: other /api/admin paths are not
        webTestClient.get().uri("/api/admin/other")
                .header("Authorization", "Bearer " + TestTokens.user("admin-1", "USER", "ADMIN"))
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void serviceErrorsArePassedThroughUnchanged() {
        webTestClient.get().uri("/api/events/999").exchange()
                .expectStatus().isNotFound()
                .expectBody().jsonPath("$.code").isEqualTo("EVENT_NOT_FOUND");
    }

    @Test
    void downServiceGives503ProblemDetail() {
        webTestClient.get().uri("/api/seats?eventId=1").exchange()
                .expectStatus().isEqualTo(503)
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.code").isEqualTo("SERVICE_UNAVAILABLE")
                .jsonPath("$.status").isEqualTo(503)
                .jsonPath("$.instance").isEqualTo("/api/seats");
    }

    @Test
    void unknownPathGives404ProblemDetail() {
        webTestClient.get().uri("/api/unknown").header("Authorization", "Bearer " + TestTokens.user("u-1", "USER"))
                .exchange()
                .expectStatus().isNotFound()
                .expectBody().jsonPath("$.code").isEqualTo("NOT_FOUND");
    }

    @Test
    void internalEndpointsAreNotExposed() {
        webTestClient.post().uri("/internal/seats/1/hold").exchange()
                .expectStatus().isNotFound()
                .expectBody().jsonPath("$.code").isEqualTo("NOT_FOUND");
        webTestClient.get().uri("/.well-known/jwks.json").exchange().expectStatus().isNotFound();
    }

    @Test
    void swaggerUiShowsEveryServiceAndTheirDescriptionsAreRouted() {
        webTestClient.get().uri("/v3/api-docs/swagger-config").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.urls.length()").isEqualTo(6)
                .jsonPath("$.urls[?(@.name == 'booking-service')].url").isEqualTo("/api-docs/booking");
        webTestClient.get().uri("/api-docs/event").exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.openapi").isEqualTo("3.1.0");
        webTestClient.get().uri("/swagger-ui.html").exchange()
                .expectStatus().is3xxRedirection();
    }

    @Test
    void healthIsUp() {
        webTestClient.get().uri("/actuator/health").exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("UP");
    }

    // ---- authentication ----

    @Test
    void protectedPathNeedsToken() {
        webTestClient.get().uri("/api/bookings/1").header("X-User-Id", "victim").exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody()
                .jsonPath("$.code").isEqualTo("UNAUTHORIZED")
                .jsonPath("$.instance").isEqualTo("/api/bookings/1");
    }

    @Test
    void validTokenSetsUserHeadersFromTokenNotFromClient() {
        webTestClient.get().uri("/api/bookings/1")
                .header("Authorization", "Bearer " + TestTokens.user("user-42", "USER", "ORGANIZER"))
                .header("X-User-Id", "victim")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.seenUser").isEqualTo("user-42")
                .jsonPath("$.seenRoles").isEqualTo("USER,ORGANIZER")
                .jsonPath("$.seenAuthorization").isEqualTo("present");
    }

    @Test
    void badTokensAreRejectedEvenOnOpenPaths() {
        RSAKey attackerKey = TestTokens.generate("identity-key"); // same kid, different key
        Date past = Date.from(Instant.now().minusSeconds(3600));
        String[] badTokens = {
                "not-a-jwt",
                TestTokens.sign(attackerKey, claims -> claims),
                TestTokens.sign(TestTokens.KEY, claims -> claims.issueTime(past).expirationTime(past)),
                TestTokens.sign(TestTokens.KEY, claims -> claims.expirationTime(null)),
                TestTokens.sign(TestTokens.KEY, claims -> claims.issuer("someone-else")),
                TestTokens.sign(TestTokens.KEY, claims -> claims.audience("other-api")),
        };
        for (String token : badTokens) {
            for (String path : new String[] {"/api/bookings/1", "/api/events/1"}) {
                webTestClient.get().uri(path).header("Authorization", "Bearer " + token).exchange()
                        .expectStatus().isUnauthorized()
                        .expectHeader().valueEquals("WWW-Authenticate", "Bearer error=\"invalid_token\"")
                        .expectBody().jsonPath("$.code").isEqualTo("INVALID_TOKEN");
            }
        }
    }

    @Test
    void randomKeyIdsDoNotMakeTheGatewayDownloadKeysForEveryRequest() {
        String valid = TestTokens.user("u-1", "USER");
        webTestClient.get().uri("/api/bookings/1").header("Authorization", "Bearer " + valid).exchange()
                .expectStatus().isOk(); // keys are cached now
        int before = JWKS_DOWNLOADS.get();
        for (int i = 0; i < 10; i++) {
            RSAKey randomKey = TestTokens.generate("kid-" + i);
            webTestClient.get().uri("/api/bookings/1")
                    .header("Authorization", "Bearer " + TestTokens.sign(randomKey, claims -> claims))
                    .exchange()
                    .expectStatus().isUnauthorized()
                    .expectBody().jsonPath("$.code").isEqualTo("INVALID_TOKEN");
        }
        // Nimbus rate limit: at most 2 downloads per 30 s, however many unknown kids arrive
        org.assertj.core.api.Assertions.assertThat(JWKS_DOWNLOADS.get() - before).isLessThanOrEqualTo(2);
    }

    @Test
    void perUserLimitStopsRequestsBeforeTheyReachTheService() {
        String token = TestTokens.user("limited-user", "USER");
        int limited = 0;
        for (int i = 0; i < 6; i++) {
            int status = webTestClient.get().uri("/api/bookings/1").header("Authorization", "Bearer " + token)
                    .exchange().returnResult(String.class).getStatus().value();
            if (status == 429) {
                limited++;
            }
        }
        // burst 3: three requests reach booking-service, the rejected ones never do
        org.assertj.core.api.Assertions.assertThat(limited).isGreaterThanOrEqualTo(2);
        org.assertj.core.api.Assertions.assertThat(BOOKING_HITS.get("limited-user").get()).isEqualTo(6 - limited);
    }

    // ---- auth endpoints (the auth bucket has burst 3 in this test, so these tests run in a fixed order) ----

    @Test
    @Order(1)
    void authEndpointsIgnoreTheAccessToken() {
        // a client may still send its expired token when it calls /api/auth/refresh
        Date past = Date.from(Instant.now().minusSeconds(3600));
        String expired = TestTokens.sign(TestTokens.KEY, claims -> claims.issueTime(past).expirationTime(past));
        webTestClient.post().uri("/api/auth/refresh").header("Authorization", "Bearer " + expired).exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.seenUser").isEqualTo("null");
    }

    @Test
    @Order(2)
    void authEndpointsAreRateLimitedPerIp() {
        int limited = 0;
        for (int i = 0; i < 6; i++) {
            // "/api/%61uth/login" is routed as /api/auth/login, so it must use the same strict bucket
            String path = i % 2 == 0 ? "/api/auth/login" : "/api/%61uth/login";
            var result = webTestClient.post().uri(builder -> URI.create(builder.build() + path)).exchange()
                    .expectBody(String.class).returnResult();
            if (result.getStatus().value() == 429) {
                limited++;
                // checked on the 429 itself: a separate request could already get a refilled token
                org.assertj.core.api.Assertions.assertThat(result.getResponseHeaders().getFirst("Retry-After"))
                        .isEqualTo("1");
                org.assertj.core.api.Assertions.assertThat(result.getResponseBody()).contains("\"RATE_LIMITED\"");
            }
        }
        // burst 3 and 1 token per second: at least 2 of 6 quick requests are rejected
        org.assertj.core.api.Assertions.assertThat(limited).isGreaterThanOrEqualTo(2);
    }

    // ---- helpers ----

    private static String seenHeaders(HttpExchange exchange) {
        var headers = exchange.getRequestHeaders();
        return "\"seenUser\":\"" + headers.getFirst("X-User-Id") + "\","
                + "\"seenRoles\":\"" + headers.getFirst("X-User-Roles") + "\","
                + "\"seenAuthorization\":\"" + (headers.getFirst("Authorization") != null ? "present" : "absent") + "\","
                + "\"seenClientIp\":\"" + headers.getFirst("X-Client-Ip") + "\","
                + "\"seenRequestId\":\"" + headers.getFirst("X-Request-Id") + "\","
                + "\"seenTraceparent\":\"" + headers.getFirst("traceparent") + "\"";
    }

    private static void send(HttpExchange exchange, int status, String body) throws IOException {
        exchange.getResponseHeaders().add("Content-Type",
                status == 200 ? "application/json" : "application/problem+json");
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    static int closedPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort(); // free port: nothing listens there after close
        }
    }
}
