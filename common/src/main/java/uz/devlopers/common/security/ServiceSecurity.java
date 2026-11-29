package uz.devlopers.common.security;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

/**
 * Builds the security filter chain of a service. The rules every service shares are here;
 * each service adds only its own endpoint rules:
 *
 * <pre>{@code
 * @Bean
 * SecurityFilterChain securityFilterChain(HttpSecurity http, ServiceSecurity security) throws Exception {
 *     return security.build(http, rules -> rules
 *             .requestMatchers(HttpMethod.GET, "/api/events", "/api/events/**").permitAll()
 *             .requestMatchers("/api/events", "/api/events/**").hasAnyRole(Roles.ORGANIZER, Roles.ADMIN));
 * }
 * }</pre>
 *
 * Order of checks: health endpoints and the OpenAPI description are open, then the service rules, then /internal/** needs the
 * SERVICE role, and everything else needs a valid token. A token of a user who must change the password works only for
 * change-password and /api/users/me ({@link PasswordChangeRequiredFilter}). Each service also lists which services may call each of its
 * /internal/** endpoints ({@link #serviceClients}), so a service token of one service cannot call another service's
 * internal API it has no business with. No sessions and no cookies: every request
 * carries its own access token, so CSRF protection is not needed.
 */
public class ServiceSecurity {

    /** Service tokens have the subject {@code service:<client id>} (see identity-service AccessTokenIssuer). */
    public static final String SERVICE_SUBJECT_PREFIX = "service:";

    private static final String SERVICE_AUTHORITY = "ROLE_" + Roles.SERVICE;

    private final SecurityProblemHandler problemHandler;

    public ServiceSecurity(SecurityProblemHandler problemHandler) {
        this.problemHandler = problemHandler;
    }

    public SecurityFilterChain build(HttpSecurity http, Customizer<AuthorizeHttpRequestsConfigurer<HttpSecurity>
            .AuthorizationManagerRequestMatcherRegistry> serviceRules) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(rules -> {
                    rules.requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info", "/error")
                            .permitAll();
                    // metrics: in docker compose actuator listens on its own port (MANAGEMENT_SERVER_PORT), which is
                    // neither published nor routed by the gateway
                    rules.requestMatchers("/actuator/prometheus").permitAll();
                    // OpenAPI description (read by the gateway's Swagger UI); switch off with SPRINGDOC_API_DOCS_ENABLED=false
                    rules.requestMatchers("/v3/api-docs", "/v3/api-docs/**").permitAll();
                    serviceRules.customize(rules);
                    rules.requestMatchers("/internal/**").hasRole(Roles.SERVICE);
                    rules.anyRequest().authenticated();
                })
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(JwtRoles.authenticationConverter()))
                        .authenticationEntryPoint(problemHandler)
                        .accessDeniedHandler(problemHandler))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(problemHandler)
                        .accessDeniedHandler(problemHandler))
                // after the token is checked, before the endpoint rules
                .addFilterAfter(new PasswordChangeRequiredFilter(problemHandler), BearerTokenAuthenticationFilter.class);
        return http.build();
    }

    /**
     * Allows a request only with a service token (role SERVICE) of one of {@code clientIds}:
     * {@code .requestMatchers("/internal/bookings/**").access(ServiceSecurity.serviceClients("payment-service"))}.
     * Other services get 403, a request without a token gets 401.
     */
    public static AuthorizationManager<RequestAuthorizationContext> serviceClients(String... clientIds) {
        Set<String> subjects = Arrays.stream(clientIds)
                .map(clientId -> SERVICE_SUBJECT_PREFIX + clientId)
                .collect(Collectors.toUnmodifiableSet());
        return (authentication, context) -> {
            boolean allowed = authentication.get() instanceof JwtAuthenticationToken token
                    && subjects.contains(token.getToken().getSubject())
                    && token.getAuthorities().stream().anyMatch(a -> SERVICE_AUTHORITY.equals(a.getAuthority()));
            return new AuthorizationDecision(allowed);
        };
    }
}
