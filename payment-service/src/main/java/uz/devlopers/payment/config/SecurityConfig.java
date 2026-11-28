package uz.devlopers.payment.config;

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
        // every logged-in user pays for their own bookings (owner checks are in PaymentService);
        // the internal API (refund of a paid booking) is only for booking-service
        return security.build(http, rules -> rules
                .requestMatchers("/internal/payments/**").access(ServiceSecurity.serviceClients("booking-service")));
    }
}
