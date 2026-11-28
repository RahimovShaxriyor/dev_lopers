package uz.devlopers.ticket.config;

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
                // checking a ticket at the entrance is staff work
                .requestMatchers(HttpMethod.POST, "/api/tickets/validate").hasAnyRole(Roles.ORGANIZER, Roles.ADMIN)
                // tickets are issued (after a confirmed payment) and cancelled (refund) only by booking-service
                .requestMatchers("/internal/tickets/**").access(ServiceSecurity.serviceClients("booking-service")));
    }
}
