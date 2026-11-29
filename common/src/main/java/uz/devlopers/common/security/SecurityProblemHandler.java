package uz.devlopers.common.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes 401 and 403 in the same Problem Details shape as {@code GlobalExceptionHandler}
 * (security errors happen in a filter, before any controller, so the advice cannot handle them).
 * <ul>
 *   <li>401 {@code INVALID_TOKEN} - a token was sent but it is forged, expired or not for this system;
 *       the client should refresh it or log in again;</li>
 *   <li>401 {@code UNAUTHORIZED} - no token at all;</li>
 *   <li>403 {@code FORBIDDEN} - valid token, but the role is not enough;</li>
 *   <li>403 {@code PASSWORD_CHANGE_REQUIRED} - the user must change the password first
 *       ({@link PasswordChangeRequiredFilter}).</li>
 * </ul>
 */
public class SecurityProblemHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final JsonMapper jsonMapper;

    public SecurityProblemHandler(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException exception) throws IOException {
        boolean invalidToken = exception instanceof InvalidBearerTokenException;
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE,
                invalidToken ? "Bearer error=\"invalid_token\"" : "Bearer");
        write(response, request, HttpStatus.UNAUTHORIZED,
                invalidToken ? "INVALID_TOKEN" : "UNAUTHORIZED",
                invalidToken ? "Access token is invalid or expired" : "Authentication required");
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException exception) throws IOException {
        write(response, request, HttpStatus.FORBIDDEN, "FORBIDDEN", "Not enough permissions for this operation");
    }

    public void passwordChangeRequired(HttpServletRequest request, HttpServletResponse response) throws IOException {
        write(response, request, HttpStatus.FORBIDDEN, PasswordChangeRequiredFilter.CODE,
                "Change your password first (POST /api/auth/change-password)");
    }

    private void write(HttpServletResponse response, HttpServletRequest request, HttpStatus status,
                       String code, String detail) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", status.getReasonPhrase());
        body.put("status", status.value());
        body.put("detail", detail);
        body.put("instance", request.getRequestURI());
        body.put("code", code);
        body.put("timestamp", Instant.now().toString());
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        jsonMapper.writeValue(response.getOutputStream(), body);
    }
}
