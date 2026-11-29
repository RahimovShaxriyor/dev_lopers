package uz.devlopers.gateway.filter;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import uz.devlopers.gateway.exception.ProblemResponses;

/**
 * The first administrator (created from .env) must change the password before using the API: its access tokens carry
 * {@value #CLAIM}{@code =true}. With such a token only GET /api/users/me and /api/auth/** (change-password, refresh,
 * logout) are routed; everything else is 403 PASSWORD_CHANGE_REQUIRED. The services check the same again
 * (common PasswordChangeRequiredFilter).
 */
@Component
public class PasswordChangeRequiredFilter implements GlobalFilter, Ordered {

    static final String CLAIM = "pwd_change_required";

    private final ProblemResponses problems;

    public PasswordChangeRequiredFilter(ProblemResponses problems) {
        this.problems = problems;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return exchange.getPrincipal()
                .filter(JwtAuthenticationToken.class::isInstance)
                .map(principal -> Boolean.TRUE.equals(((JwtAuthenticationToken) principal).getToken()
                        .getClaimAsBoolean(CLAIM)))
                .defaultIfEmpty(false)
                .flatMap(mustChange -> mustChange && !isAllowed(exchange)
                        ? problems.write(exchange, HttpStatus.FORBIDDEN, "PASSWORD_CHANGE_REQUIRED",
                                "Change your password first (POST /api/auth/change-password)")
                        : chain.filter(exchange));
    }

    private static boolean isAllowed(ServerWebExchange exchange) {
        String path = exchange.getRequest().getPath().pathWithinApplication().value();
        return RateLimits.isAuthApi(exchange)
                || (HttpMethod.GET.equals(exchange.getRequest().getMethod()) && "/api/users/me".equals(path));
    }

    /** After the per-user rate limit (-100), before the user headers and routing. */
    @Override
    public int getOrder() {
        return -90;
    }
}
