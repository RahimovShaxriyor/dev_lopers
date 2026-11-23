package uz.devlopers.identity.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Tokens for the client. {@code expiresIn} and {@code refreshExpiresIn} are in seconds.
 * Service tokens have no refresh token (the service simply asks for a new one).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TokenResponse(String accessToken, String tokenType, long expiresIn,
                            String refreshToken, Long refreshExpiresIn) {

    public static final String BEARER = "Bearer";
}
