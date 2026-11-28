package uz.devlopers.identity.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;
import uz.devlopers.common.security.Roles;
import uz.devlopers.common.security.ServiceSecurity;

@Configuration
public class SecurityConfig {

    static final String CHANGE_PASSWORD = "/api/auth/change-password";

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, ServiceSecurity security) throws Exception {
        return security.build(http, rules -> rules
                // the only /api/auth endpoint for a logged-in user (it also needs the current password)
                .requestMatchers(HttpMethod.POST, CHANGE_PASSWORD).authenticated()
                // login, registration and token refresh are done without an access token
                .requestMatchers("/api/auth/**", "/.well-known/jwks.json").permitAll()
                // services prove who they are with client id + secret in the body
                .requestMatchers(HttpMethod.POST, "/internal/auth/token").permitAll()
                .requestMatchers(HttpMethod.PUT, "/api/users/*/roles").hasRole(Roles.ADMIN)
                .requestMatchers(HttpMethod.POST, "/api/users/*/block", "/api/users/*/unblock").hasRole(Roles.ADMIN)
                .requestMatchers("/api/admin/**").hasRole(Roles.ADMIN));
    }

    /**
     * Login, registration, refresh and logout do not use the access token. A client that still sends its
     * expired access token to /api/auth/refresh must get new tokens, not 401. Spring Security picks up
     * this bean automatically. Change-password is the exception: it is done by a logged-in user.
     */
    @Bean
    public BearerTokenResolver bearerTokenResolver() {
        DefaultBearerTokenResolver resolver = new DefaultBearerTokenResolver();
        return request -> request.getRequestURI().startsWith("/api/auth/")
                && !request.getRequestURI().equals(CHANGE_PASSWORD) ? null : resolver.resolve(request);
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
