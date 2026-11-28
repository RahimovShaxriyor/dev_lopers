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

        RSAKey first = new JwtKeyConfig().signingKey(properties(file.toString()));
        RSAKey second = new JwtKeyConfig().signingKey(properties(file.toString()));

        assertThat(first.isPrivate()).isTrue();
        assertThat(first.getKeyID()).isEqualTo(second.getKeyID());
        assertThat(first.toPublicJWK().isPrivate()).isFalse();
    }

    @Test
    void rejectsFileThatIsNotPkcs8() throws Exception {
        Path file = Files.writeString(dir.resolve("key.pem"), "-----BEGIN RSA PRIVATE KEY-----\nabc\n");
        assertThatThrownBy(() -> new JwtKeyConfig().signingKey(properties(file.toString())))
                .hasMessageContaining("PKCS#8");
    }

    private static IdentityProperties properties(String keyFile) {
        return new IdentityProperties(java.time.Duration.ofMinutes(15), java.time.Duration.ofDays(30),
                java.time.Duration.ofMinutes(5), keyFile, java.time.Duration.ofDays(90), 2,
                new IdentityProperties.LoginLockout(5, java.time.Duration.ofMinutes(15)),
                new IdentityProperties.Admin("", ""), Map.of());
    }
}
