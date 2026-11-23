package uz.devlopers.identity.controller;

import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import uz.devlopers.identity.config.IdentityProperties;
import uz.devlopers.identity.dto.TokenResponse;

/**
 * Refresh token in an HttpOnly cookie for the web site: JavaScript never sees it, so an XSS cannot steal it.
 * <ul>
 *   <li>The cookie mode is used only when the request has the header {@code X-Refresh-Mode: cookie}.
 *       A cross-site form cannot add custom headers, which (with SameSite=Strict) protects against CSRF.</li>
 *   <li>Without the header everything works as before: the refresh token is in the JSON body
 *       (mobile apps, scripts, tests).</li>
 *   <li>Path /api/auth: the browser sends the cookie only to login/refresh/logout, nowhere else.</li>
 * </ul>
 */
@Component
public class RefreshCookies {

    public static final String MODE_HEADER = "X-Refresh-Mode";
    public static final String COOKIE_NAME = "chipta_refresh";
    private static final String COOKIE_MODE = "cookie";
    private static final String PATH = "/api/auth";

    private final Duration ttl;
    private final boolean secure;

    public RefreshCookies(IdentityProperties properties,
                          @Value("${identity.refresh-cookie.secure:true}") boolean secure) {
        this.ttl = properties.refreshTokenTtl();
        this.secure = secure;
    }

    public static boolean isCookieMode(String modeHeader) {
        return COOKIE_MODE.equalsIgnoreCase(modeHeader);
    }

    /** Cookie mode: puts the refresh token into the cookie and removes it from the body. */
    public TokenResponse deliver(TokenResponse tokens, String modeHeader, HttpServletResponse response) {
        if (!isCookieMode(modeHeader) || tokens.refreshToken() == null) {
            return tokens;
        }
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(tokens.refreshToken(), ttl).toString());
        return new TokenResponse(tokens.accessToken(), tokens.tokenType(), tokens.expiresIn(), null,
                tokens.refreshExpiresIn());
    }

    public void clear(HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString());
    }

    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(COOKIE_NAME, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Strict")
                .path(PATH)
                .maxAge(maxAge)
                .build();
    }
}
