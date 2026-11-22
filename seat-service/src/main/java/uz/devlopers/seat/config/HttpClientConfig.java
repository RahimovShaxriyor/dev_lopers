package uz.devlopers.seat.config;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;
import uz.devlopers.common.client.RestClients;

@Configuration
public class HttpClientConfig {

    @Bean
    public RestClient eventServiceRestClient(@Value("${clients.event-service.url}") String baseUrl,
                                             @Value("${clients.connect-timeout:PT2S}") Duration connectTimeout,
                                             @Value("${clients.read-timeout:PT5S}") Duration readTimeout) {
        return RestClients.create(baseUrl, connectTimeout, readTimeout);
    }
}
