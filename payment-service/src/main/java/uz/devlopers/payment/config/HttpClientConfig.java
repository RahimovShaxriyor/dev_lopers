package uz.devlopers.payment.config;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;
import uz.devlopers.common.client.RestClients;

@Configuration
public class HttpClientConfig {

    /** Confirming a booking calls seat-service and ticket-service, so the read timeout is longer. */
    @Bean
    public RestClient bookingServiceRestClient(@Value("${clients.booking-service.url}") String baseUrl,
                                               @Value("${clients.connect-timeout:PT2S}") Duration connectTimeout,
                                               @Value("${clients.read-timeout:PT15S}") Duration readTimeout) {
        return RestClients.create(baseUrl, connectTimeout, readTimeout);
    }
}
