package uz.devlopers.identity.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.jwk.RSAKey;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;
import uz.devlopers.common.config.InsecureConfigurationException;
import uz.devlopers.identity.config.IdentityProperties;
import uz.devlopers.identity.config.JwtKeyConfig;

class JwtKeyConfigTest {

    @TempDir
    Path dir;

    @Test
    void readsPkcs8PemAndDerivesTheSameKeyIdEveryTime() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        String pem = "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(generator.generateKeyPair().getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n";
        Path file = Files.writeString(dir.resolve("key.pem"), pem);

        RSAKey first = new JwtKeyConfig().signingKey(properties(file.toString()), new MockEnvironment());
        RSAKey second = new JwtKeyConfig().signingKey(properties(file.toString()), new MockEnvironment());

        assertThat(first.isPrivate()).isTrue();
        assertThat(first.getKeyID()).isEqualTo(second.getKeyID());
        assertThat(first.toPublicJWK().isPrivate()).isFalse();
    }

    @Test
    void rejectsFileThatIsNotPkcs8() throws Exception {
        Path file = Files.writeString(dir.resolve("key.pem"), "-----BEGIN RSA PRIVATE KEY-----\nabc\n");
        assertThatThrownBy(() -> new JwtKeyConfig().signingKey(properties(file.toString()), new MockEnvironment()))
                .hasMessageContaining("PKCS#8");
    }

    @Test
    void prodProfileRefusesTheTemporaryKey() throws Exception {
        MockEnvironment prod = new MockEnvironment();
        prod.setActiveProfiles("prod");
        assertThatThrownBy(() -> new JwtKeyConfig().signingKey(properties(""), prod))
                .isInstanceOf(InsecureConfigurationException.class)
                .hasMessageContaining("JWT_PRIVATE_KEY_FILE");
        // other profiles still get a temporary key
        assertThat(new JwtKeyConfig().signingKey(properties(""), new MockEnvironment()).isPrivate()).isTrue();
    }

    @Test
    void serviceClientSecretsMustBeStrongButMayBeEmpty() {
        assertThatThrownBy(() -> properties("", Map.of("booking-service", "change-me-booking-secret")))
                .isInstanceOf(InsecureConfigurationException.class)
                .hasMessageContaining("identity.service-clients.booking-service");
        assertThatThrownBy(() -> properties("", Map.of("booking-service", "short-secret")))
                .hasMessageContaining("too short");
        assertThat(properties("", Map.of("booking-service", "")).serviceClients()).containsKey("booking-service");
    }

    private static IdentityProperties properties(String keyFile) {
        return properties(keyFile, Map.of());
    }

    private static IdentityProperties properties(String keyFile, Map<String, String> serviceClients) {
        return new IdentityProperties(java.time.Duration.ofMinutes(15), java.time.Duration.ofDays(30),
                java.time.Duration.ofMinutes(5), keyFile, java.time.Duration.ofDays(90), 2,
                new IdentityProperties.LoginLockout(5, java.time.Duration.ofMinutes(15)),
                new IdentityProperties.Admin("", ""), serviceClients);
    }
}
