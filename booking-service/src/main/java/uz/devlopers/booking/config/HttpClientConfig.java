package uz.devlopers.booking.config;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;
import uz.devlopers.common.client.RestClients;
import uz.devlopers.common.security.ServiceTokenInterceptor;

/** Calls go to /internal/** of other services, so every request carries this service's own token. */
@Configuration
public class HttpClientConfig {

    @Bean
    public RestClient seatServiceRestClient(@Value("${clients.seat-service.url}") String baseUrl,
                                            @Value("${clients.connect-timeout:PT2S}") Duration connectTimeout,
                                            @Value("${clients.read-timeout:PT5S}") Duration readTimeout,
                                            ServiceTokenInterceptor serviceToken) {
        return RestClients.create(baseUrl, connectTimeout, readTimeout, serviceToken);
    }

    @Bean
    public RestClient ticketServiceRestClient(@Value("${clients.ticket-service.url}") String baseUrl,
                                              @Value("${clients.connect-timeout:PT2S}") Duration connectTimeout,
                                              @Value("${clients.read-timeout:PT5S}") Duration readTimeout,
                                              ServiceTokenInterceptor serviceToken) {
        return RestClients.create(baseUrl, connectTimeout, readTimeout, serviceToken);
    }
}
