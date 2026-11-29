package uz.devlopers.payment.config;

import io.micrometer.observation.ObservationRegistry;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;
import uz.devlopers.common.client.RestClients;
import uz.devlopers.common.security.ServiceTokenInterceptor;

@Configuration
public class HttpClientConfig {

    /**
     * Calls /internal/** of booking-service with this service's own token. Confirming a booking calls seat-service and
     * ticket-service, so the read timeout (30 s) is longer than that whole chain (ADR 0010).
     */
    @Bean
    public RestClient bookingServiceRestClient(@Value("${clients.booking-service.url}") String baseUrl,
                                               @Value("${clients.connect-timeout:PT2S}") Duration connectTimeout,
                                               @Value("${clients.read-timeout:PT30S}") Duration readTimeout,
                                               ServiceTokenInterceptor serviceToken,
                                               ObservationRegistry observationRegistry) {
        return RestClients.create(baseUrl, connectTimeout, readTimeout, observationRegistry, serviceToken);
    }
}
