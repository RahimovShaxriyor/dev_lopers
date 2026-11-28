package uz.devlopers.booking.config;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;
import uz.devlopers.common.client.RestClients;
import uz.devlopers.common.security.ServiceTokenInterceptor;

/**
 * Calls go to /internal/** of other services, so every request carries this service's own token.
 * Read timeouts: seat-service holds call event-service (2 s connect + 5 s read), so 10 s; issuing a ticket is a
 * local insert, so 5 s. Confirming a booking (sell + ticket) therefore takes at most 2+10 + 2+5 = 19 s, plus up to
 * 7 s once in a while for a new service token: payment-service waits longer than that (ADR 0010).
 */
@Configuration
public class HttpClientConfig {

    @Bean
    public RestClient seatServiceRestClient(@Value("${clients.seat-service.url}") String baseUrl,
                                            @Value("${clients.connect-timeout:PT2S}") Duration connectTimeout,
                                            @Value("${clients.seat-service.read-timeout:PT10S}") Duration readTimeout,
                                            ServiceTokenInterceptor serviceToken) {
        return RestClients.create(baseUrl, connectTimeout, readTimeout, serviceToken);
    }

    @Bean
    public RestClient ticketServiceRestClient(@Value("${clients.ticket-service.url}") String baseUrl,
                                              @Value("${clients.connect-timeout:PT2S}") Duration connectTimeout,
                                              @Value("${clients.ticket-service.read-timeout:PT5S}") Duration readTimeout,
                                              ServiceTokenInterceptor serviceToken) {
        return RestClients.create(baseUrl, connectTimeout, readTimeout, serviceToken);
    }
}
