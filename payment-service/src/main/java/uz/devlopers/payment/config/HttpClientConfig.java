package uz.devlopers.payment.config;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class HttpClientConfig {

    /** Confirming a booking calls seat-service and ticket-service, so the read timeout is longer. */
    @Bean
    public RestClient bookingServiceRestClient(@Value("${clients.booking-service.url}") String baseUrl,
                                               @Value("${clients.connect-timeout:PT2S}") Duration connectTimeout,
                                               @Value("${clients.read-timeout:PT15S}") Duration readTimeout) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(readTimeout);
        return RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
    }
}
