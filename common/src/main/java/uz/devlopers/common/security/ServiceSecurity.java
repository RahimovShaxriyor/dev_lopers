package uz.devlopers.common.security;

import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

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
 * SERVICE role, and everything else needs a valid token. No sessions and no cookies: every request
 * carries its own access token, so CSRF protection is not needed.
 */
public class ServiceSecurity {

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
                        .accessDeniedHandler(problemHandler));
        return http.build();
    }
}
