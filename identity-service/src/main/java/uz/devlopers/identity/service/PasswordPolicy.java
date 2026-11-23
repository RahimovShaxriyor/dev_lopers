package uz.devlopers.identity.service;

import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import uz.devlopers.common.exception.ApiException;

/**
 * Password rules: at least 8 characters, at most 72 bytes in UTF-8 (BCrypt ignores everything
 * after 72 bytes, so a longer password would silently be cut).
 */
@Component
public class PasswordPolicy {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_BYTES = 72;

    public void check(String password) {
        if (password == null || password.length() < MIN_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PASSWORD_TOO_SHORT",
                    "Password must have at least " + MIN_LENGTH + " characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PASSWORD_TOO_LONG",
                    "Password must not be longer than " + MAX_BYTES + " bytes");
        }
    }
}
