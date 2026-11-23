package uz.devlopers.gateway.filter;

import java.util.List;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import uz.devlopers.gateway.security.SecurityConfig;

/**
 * Removes X-User-Id / X-User-Roles sent by the client (they could be forged) and, for an authenticated
 * request, sets them from the verified token. The services do not trust these headers anyway - they read
 * the user from the token - the headers are for logs and tracing only.
 */
@Component
public class UserHeadersFilter implements GlobalFilter, Ordered {

    public static final String USER_ID = "X-User-Id";
    public static final String USER_ROLES = "X-User-Roles";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        return exchange.getPrincipal()
                .filter(JwtAuthenticationToken.class::isInstance)
                .map(principal -> ((JwtAuthenticationToken) principal).getToken())
                .map(jwt -> withUserHeaders(exchange, jwt))
                .defaultIfEmpty(withoutUserHeaders(exchange))
                .flatMap(chain::filter);
    }

    private static ServerWebExchange withUserHeaders(ServerWebExchange exchange, Jwt jwt) {
        List<String> roles = jwt.getClaimAsStringList(SecurityConfig.ROLES_CLAIM);
        ServerHttpRequest request = exchange.getRequest().mutate().headers(headers -> {
            headers.set(USER_ID, jwt.getSubject());
            headers.set(USER_ROLES, roles == null ? "" : String.join(",", roles));
        }).build();
        return exchange.mutate().request(request).build();
    }

    private static ServerWebExchange withoutUserHeaders(ServerWebExchange exchange) {
        ServerHttpRequest request = exchange.getRequest().mutate().headers(headers -> {
            headers.remove(USER_ID);
            headers.remove(USER_ROLES);
        }).build();
        return exchange.mutate().request(request).build();
    }

    @Override
    public int getOrder() {
        return 0;
    }
}
