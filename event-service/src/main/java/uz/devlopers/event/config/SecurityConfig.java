package uz.devlopers.event.config;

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
                // anybody can read events (drafts only their organizer and admins, see EventService);
                // only organizers and admins can create them, and change only their own
                .requestMatchers(HttpMethod.GET, "/api/events", "/api/events/**").permitAll()
                .requestMatchers("/api/events", "/api/events/**").hasAnyRole(Roles.ORGANIZER, Roles.ADMIN)
                // event status and owner are read by seat-service (seats, holds), ticket-service (scans) and
                // booking-service (refund window, cancelled events)
                .requestMatchers("/internal/events/**")
                .access(ServiceSecurity.serviceClients("seat-service", "ticket-service", "booking-service")));
    }
}
