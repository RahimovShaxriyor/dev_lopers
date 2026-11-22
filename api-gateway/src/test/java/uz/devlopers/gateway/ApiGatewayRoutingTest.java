package uz.devlopers.gateway;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * A tiny in-process HTTP server plays the role of event-service. Other services point to
 * a closed port, so the gateway's own "service unavailable" error can be checked.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class ApiGatewayRoutingTest {

    private static HttpServer fakeEventService;

    @Autowired
    private WebTestClient webTestClient;

    @BeforeAll
    static void startFakeService() throws IOException {
        fakeEventService = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        fakeEventService.createContext("/api/events", exchange -> {
            boolean found = exchange.getRequestURI().getPath().equals("/api/events/1");
            String userHeader = String.valueOf(exchange.getRequestHeaders().getFirst("X-User-Id"));
            String body = found
                    ? "{\"id\":1,\"title\":\"Jazz\",\"seenUser\":\"" + userHeader + "\"}"
                    : "{\"status\":404,\"code\":\"EVENT_NOT_FOUND\"}";
            exchange.getResponseHeaders().add("Content-Type", found ? "application/json" : "application/problem+json");
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(found ? 200 : 404, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        fakeEventService.start();
    }

    @AfterAll
    static void stopFakeService() {
        fakeEventService.stop(0);
    }

    @DynamicPropertySource
    static void serviceUrls(DynamicPropertyRegistry registry) throws IOException {
        registry.add("EVENT_SERVICE_URL", () -> "http://localhost:" + fakeEventService.getAddress().getPort());
        String closed = "http://localhost:" + closedPort();
        registry.add("SEAT_SERVICE_URL", () -> closed);
        registry.add("BOOKING_SERVICE_URL", () -> closed);
        registry.add("PAYMENT_SERVICE_URL", () -> closed);
        registry.add("TICKET_SERVICE_URL", () -> closed);
    }

    @Test
    void routesEventsAndPassesHeaders() {
        webTestClient.get().uri("/api/events/1").header("X-User-Id", "u-1").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.title").isEqualTo("Jazz")
                .jsonPath("$.seenUser").isEqualTo("u-1");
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
        webTestClient.get().uri("/api/unknown").exchange()
                .expectStatus().isNotFound()
                .expectBody().jsonPath("$.code").isEqualTo("NOT_FOUND");
    }

    @Test
    void internalEndpointsAreNotExposed() {
        webTestClient.post().uri("/internal/seats/1/hold").exchange()
                .expectStatus().isNotFound()
                .expectBody().jsonPath("$.code").isEqualTo("NOT_FOUND");
    }

    @Test
    void healthIsUp() {
        webTestClient.get().uri("/actuator/health").exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("UP");
    }

    private static int closedPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort(); // free port: nothing listens there after close
        }
    }
}
