package uz.devlopers.ticket.config;

import io.micrometer.observation.ObservationRegistry;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;
import uz.devlopers.common.client.RestClients;
import uz.devlopers.common.security.ServiceTokenInterceptor;

/** Calls go to /internal/** of event-service, so every request carries this service's own token. */
@Configuration
public class HttpClientConfig {

    @Bean
    public RestClient eventServiceRestClient(@Value("${clients.event-service.url}") String baseUrl,
                                             @Value("${clients.connect-timeout:PT2S}") Duration connectTimeout,
                                             @Value("${clients.read-timeout:PT5S}") Duration readTimeout,
                                             ServiceTokenInterceptor serviceToken,
                                             ObservationRegistry observationRegistry) {
        return RestClients.create(baseUrl, connectTimeout, readTimeout, observationRegistry, serviceToken);
    }
}
