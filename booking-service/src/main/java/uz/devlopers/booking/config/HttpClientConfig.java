package uz.devlopers.booking.config;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class HttpClientConfig {

    @Bean
    public RestClient seatServiceRestClient(@Value("${clients.seat-service.url}") String baseUrl,
                                            @Value("${clients.connect-timeout:PT2S}") Duration connectTimeout,
                                            @Value("${clients.read-timeout:PT5S}") Duration readTimeout) {
        return build(baseUrl, connectTimeout, readTimeout);
    }

    @Bean
    public RestClient ticketServiceRestClient(@Value("${clients.ticket-service.url}") String baseUrl,
                                              @Value("${clients.connect-timeout:PT2S}") Duration connectTimeout,
                                              @Value("${clients.read-timeout:PT5S}") Duration readTimeout) {
        return build(baseUrl, connectTimeout, readTimeout);
    }

    private static RestClient build(String baseUrl, Duration connectTimeout, Duration readTimeout) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(readTimeout);
        return RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
    }
}
