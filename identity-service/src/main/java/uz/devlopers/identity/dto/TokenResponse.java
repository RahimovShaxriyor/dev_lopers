package uz.devlopers.identity.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Tokens for the client. {@code expiresIn} and {@code refreshExpiresIn} are in seconds.
 * Service tokens have no refresh token (the service simply asks for a new one).
 * {@code mustChangePassword} (user tokens only): true = the access token works only for change-password and
 * /api/users/me until the password is changed (403 PASSWORD_CHANGE_REQUIRED elsewhere).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TokenResponse(String accessToken, String tokenType, long expiresIn,
                            String refreshToken, Long refreshExpiresIn, Boolean mustChangePassword) {

    public static final String BEARER = "Bearer";

    /** The same tokens without the refresh token (it went into the HttpOnly cookie). */
    public TokenResponse withoutRefreshToken() {
        return new TokenResponse(accessToken, tokenType, expiresIn, null, refreshExpiresIn, mustChangePassword);
    }
}
