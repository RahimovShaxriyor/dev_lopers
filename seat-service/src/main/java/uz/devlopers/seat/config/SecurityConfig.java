package uz.devlopers.seat.config;

import org.springframework.http.HttpMethod;
import uz.devlopers.common.security.Roles;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import uz.devlopers.common.security.ServiceSecurity;

/** Endpoint rules of this service. Shared rules (health, /internal/**, JWT checks) are in ServiceSecurity. */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, ServiceSecurity security) throws Exception {
        return security.build(http, rules -> rules
                // anybody can see seats; only organizers and admins can add them
                .requestMatchers(HttpMethod.GET, "/api/seats", "/api/seats/**").permitAll()
                .requestMatchers("/api/seats", "/api/seats/**").hasAnyRole(Roles.ORGANIZER, Roles.ADMIN)
                // hold, extend, sell and release are done only by booking-service
                .requestMatchers("/internal/seats/**").access(ServiceSecurity.serviceClients("booking-service")));
    }
}
