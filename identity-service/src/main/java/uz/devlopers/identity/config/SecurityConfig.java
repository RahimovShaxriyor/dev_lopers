package uz.devlopers.identity.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import uz.devlopers.common.security.Roles;
import uz.devlopers.common.security.ServiceSecurity;

@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, ServiceSecurity security) throws Exception {
        return security.build(http, rules -> rules
                // login, registration and token refresh are done without an access token
                .requestMatchers("/api/auth/**", "/.well-known/jwks.json").permitAll()
                // services prove who they are with client id + secret in the body
                .requestMatchers(HttpMethod.POST, "/internal/auth/token").permitAll()
                .requestMatchers(HttpMethod.PUT, "/api/users/*/roles").hasRole(Roles.ADMIN));
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
