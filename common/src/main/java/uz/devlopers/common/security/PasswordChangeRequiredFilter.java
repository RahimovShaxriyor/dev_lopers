package uz.devlopers.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * A user who must change the password (the first administrator, created from .env) gets access tokens with the claim
 * {@value #CLAIM}{@code =true}. With such a token only these calls work: POST /api/auth/change-password,
 * GET /api/users/me and the other /api/auth/** endpoints (refresh, logout); everything else is 403
 * {@value #CODE}. The gateway refuses the same requests first; this is the second check in every service
 * (defence in depth, like the token check itself).
 */
public class PasswordChangeRequiredFilter extends OncePerRequestFilter {

    /** Access token claim set by identity-service while users.must_change_password is true. */
    public static final String CLAIM = "pwd_change_required";
    public static final String CODE = "PASSWORD_CHANGE_REQUIRED";

    private final SecurityProblemHandler problemHandler;

    public PasswordChangeRequiredFilter(SecurityProblemHandler problemHandler) {
        this.problemHandler = problemHandler;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken token
                && Boolean.TRUE.equals(token.getToken().getClaimAsBoolean(CLAIM))
                && !isAllowed(request.getMethod(), request.getRequestURI())) {
            problemHandler.passwordChangeRequired(request, response);
            return;
        }
        chain.doFilter(request, response);
    }

    /** Also used by tests; the gateway has the same list. */
    public static boolean isAllowed(String method, String path) {
        return path.startsWith("/api/auth/") || ("GET".equals(method) && "/api/users/me".equals(path));
    }
}
