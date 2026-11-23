package uz.devlopers.identity.controller;

import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import uz.devlopers.common.exception.UnauthorizedException;
import uz.devlopers.identity.dto.LoginRequest;
import uz.devlopers.identity.dto.RefreshTokenRequest;
import uz.devlopers.identity.dto.RegisterRequest;
import uz.devlopers.identity.dto.TokenResponse;
import uz.devlopers.identity.dto.UserResponse;
import uz.devlopers.identity.service.AuthService;

/** Public API (gateway: /api/auth/**). No access token is needed here. */
@SecurityRequirements // shown in Swagger without the lock: these endpoints do not use the access token
@Tag(name = "Auth", description = "Registration, login and tokens")
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final RefreshCookies refreshCookies;

    public AuthController(AuthService authService, RefreshCookies refreshCookies) {
        this.authService = authService;
        this.refreshCookies = refreshCookies;
    }

    @PostMapping("/register")
    public ResponseEntity<UserResponse> register(@Valid @RequestBody RegisterRequest request) {
        UserResponse user = authService.register(request);
        return ResponseEntity.created(URI.create("/api/users/me")).body(user);
    }

    /** Web clients send {@code X-Refresh-Mode: cookie}: the refresh token then goes into an HttpOnly cookie. */
    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest request,
                               @RequestHeader(value = RefreshCookies.MODE_HEADER, required = false) String mode,
                               HttpServletResponse response) {
        return refreshCookies.deliver(authService.login(request), mode, response);
    }

    /** The refresh token comes from the body, or (cookie mode only) from the HttpOnly cookie. */
    @PostMapping("/refresh")
    public TokenResponse refresh(@Valid @RequestBody(required = false) RefreshTokenRequest request,
                                 @RequestHeader(value = RefreshCookies.MODE_HEADER, required = false) String mode,
                                 @CookieValue(name = RefreshCookies.COOKIE_NAME, required = false) String cookie,
                                 HttpServletResponse response) {
        String token = refreshToken(request, mode, cookie);
        try {
            return refreshCookies.deliver(authService.refresh(token), mode, response);
        } catch (UnauthorizedException e) {
            if (RefreshCookies.isCookieMode(mode)) {
                refreshCookies.clear(response); // the cookie is useless now: remove it
            }
            throw e;
        }
    }

    /** Revokes the refresh token (and its family). Always 204, also for an unknown token. */
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@Valid @RequestBody(required = false) RefreshTokenRequest request,
                       @RequestHeader(value = RefreshCookies.MODE_HEADER, required = false) String mode,
                       @CookieValue(name = RefreshCookies.COOKIE_NAME, required = false) String cookie,
                       HttpServletResponse response) {
        String token = tokenFrom(request, mode, cookie);
        if (token != null && !token.isBlank()) {
            authService.logout(token);
        }
        if (RefreshCookies.isCookieMode(mode)) {
            refreshCookies.clear(response);
        }
    }

    /** The cookie is read only in cookie mode (with the custom header), never for plain requests. */
    private static String tokenFrom(RefreshTokenRequest request, String mode, String cookie) {
        if (request != null) {
            return request.refreshToken();
        }
        return RefreshCookies.isCookieMode(mode) ? cookie : null;
    }

    private static String refreshToken(RefreshTokenRequest request, String mode, String cookie) {
        String token = tokenFrom(request, mode, cookie);
        if (token == null || token.isBlank()) {
            throw new UnauthorizedException("INVALID_REFRESH_TOKEN", "Refresh token is missing");
        }
        return token;
    }
}
