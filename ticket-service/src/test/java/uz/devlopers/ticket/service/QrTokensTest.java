package uz.devlopers.ticket.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import uz.devlopers.common.config.InsecureConfigurationException;

class QrTokensTest {

    private static final String SECRET = "test-qr-secret-0123456789abcdef0123456789";

    private final QrTokens tokens = new QrTokens(SECRET);

    @Test
    void tokensAreUrlSafeStableAndUnique() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 1_000; i++) {
            UUID id = UUID.randomUUID();
            String token = tokens.tokenFor(id);
            assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]+");
            assertThat(tokens.tokenFor(id)).isEqualTo(token);
            seen.add(token);
        }
        assertThat(seen).hasSize(1_000);
    }

    @Test
    void anotherSecretGivesAnotherToken() {
        UUID id = UUID.randomUUID();
        assertThat(new QrTokens(SECRET + "x").tokenFor(id)).isNotEqualTo(tokens.tokenFor(id));
    }

    @Test
    void hashIsSha256Hex() {
        // SHA-256("abc"), FIPS 180-2 test vector
        assertThat(QrTokens.hash("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void missingOrShortSecretFailsFast() {
        assertThatThrownBy(() -> new QrTokens("")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new QrTokens("short")).isInstanceOf(IllegalStateException.class);
        // the placeholder of .env.example is refused even when it is long enough
        assertThatThrownBy(() -> new QrTokens("change-me-change-me-change-me-change-me"))
                .isInstanceOf(InsecureConfigurationException.class)
                .hasMessageContaining("placeholder");
    }
}
