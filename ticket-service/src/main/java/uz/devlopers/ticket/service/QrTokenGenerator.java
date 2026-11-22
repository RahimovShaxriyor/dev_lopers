package uz.devlopers.ticket.service;

import java.security.SecureRandom;
import java.util.Base64;
import org.springframework.stereotype.Component;

/**
 * Generates unguessable QR tokens: 32 random bytes (256 bits) from SecureRandom,
 * encoded as URL-safe Base64 without padding (43 characters).
 */
@Component
public class QrTokenGenerator {

    private static final int TOKEN_BYTES = 32;

    private final SecureRandom random = new SecureRandom();

    public String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
