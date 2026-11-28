package uz.devlopers.ticket.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * QR tokens of tickets.
 *
 * <p>The token is {@code HMAC-SHA256(secret, ticketId)}, encoded as URL-safe Base64 without padding
 * (43 characters, 256 bits). It is never stored: the owner gets it derived again on every read, and the
 * database keeps only {@link #hash(String) SHA-256 of the token} for the entrance lookup. Without the
 * secret a database dump cannot be turned into valid tokens.
 *
 * <p>Trade-off: changing the secret changes every token, so all issued QR codes stop working.
 */
@Component
public class QrTokens {

    static final int MIN_SECRET_LENGTH = 32;
    private static final String HMAC = "HmacSHA256";

    private final SecretKeySpec key;

    public QrTokens(@Value("${ticket.qr.secret:}") String secret) {
        if (secret == null || secret.length() < MIN_SECRET_LENGTH) {
            throw new IllegalStateException(
                    "ticket.qr.secret (QR_TOKEN_SECRET) must be set, at least " + MIN_SECRET_LENGTH + " characters");
        }
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC);
    }

    /** The token shown to the owner as a QR code. */
    public String tokenFor(UUID ticketId) {
        try {
            Mac mac = Mac.getInstance(HMAC);
            mac.init(key);
            byte[] bytes = mac.doFinal(ticketId.toString().getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is not available", e);
        }
    }

    /** SHA-256 of a token as 64 lowercase hex characters: the value stored in {@code qr_token_hash}. */
    public static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
