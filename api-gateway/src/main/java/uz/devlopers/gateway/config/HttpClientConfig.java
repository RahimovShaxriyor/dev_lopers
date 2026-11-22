package uz.devlopers.gateway.config;

import java.time.Duration;
import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Reactor Netty caches DNS answers. In Docker a recreated service container gets a new IP,
 * and with a long cache the gateway kept calling the old IP ("Connection refused" -> 503)
 * until restarted. A short cache makes the gateway follow the new address within seconds.
 */
@Configuration
public class HttpClientConfig {

    @Bean
    public HttpClientCustomizer shortDnsCacheCustomizer() {
        return httpClient -> httpClient.resolver(spec -> spec
                .cacheMaxTimeToLive(Duration.ofSeconds(5))
                .cacheNegativeTimeToLive(Duration.ZERO));
    }
}
