package uz.devlopers.gateway.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKMatcher;
import com.nimbusds.jose.jwk.JWKSelector;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** A fake JWKS endpoint of identity-service that can be switched off. */
class JwksKeySourceTest {

    private HttpServer server;

    @BeforeEach
    void start() throws Exception {
        RSAKey key = new RSAKeyGenerator(2048).keyID("key-1").generate();
        byte[] jwks = ("{\"keys\":[" + key.toPublicJWK().toJSONString() + "]}").getBytes(StandardCharsets.UTF_8);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/.well-known/jwks.json", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, jwks.length);
            exchange.getResponseBody().write(jwks);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0); // stopping a stopped server is a no-op
    }

    @Test
    void lastKeysStayInUseWhileIdentityServiceIsDown() throws Exception {
        String uri = "http://127.0.0.1:" + server.getAddress().getPort() + "/.well-known/jwks.json";
        JwksKeySource keys = JwksKeySource.create(uri, Duration.ofSeconds(1), Duration.ofSeconds(1), Duration.ofSeconds(1));
        JWKSelector selector = new JWKSelector(new JWKMatcher.Builder().keyID("key-1").build());
        assertThat(keys.get(selector, null)).extracting(JWK::getKeyID).containsExactly("key-1");

        server.stop(0);
        Thread.sleep(1_500); // the 1 s cache has expired and identity-service does not answer

        assertThat(keys.get(selector, null)).extracting(JWK::getKeyID).containsExactly("key-1");
    }
}
