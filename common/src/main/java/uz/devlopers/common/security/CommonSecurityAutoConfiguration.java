package uz.devlopers.common.security;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.databind.json.JsonMapper;
import uz.devlopers.common.client.RestClients;

/**
 * Security beans shared by all MVC services: JWT checking with the public keys of identity-service
 * (JWKS), Problem Details for 401/403, the {@link CurrentUser} parameter and the service token client.
 */
@AutoConfiguration
@EnableConfigurationProperties({JwtProperties.class, ServiceClientProperties.class})
public class CommonSecurityAutoConfiguration {

    /**
     * Checks RS256 signature with keys downloaded from identity-service (cached; downloaded again when
     * an unknown key id appears), plus exp, iss and aud. identity-service declares its own decoder.
     */
    @Bean
    @ConditionalOnMissingBean
    public JwtDecoder jwtDecoder(JwtProperties properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.connectTimeout());
        requestFactory.setReadTimeout(properties.readTimeout());
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(properties.jwkSetUri())
                .restOperations(new RestTemplate(requestFactory))
                .build();
        decoder.setJwtValidator(JwtValidation.validator(properties.issuer(), properties.audience()));
        return decoder;
    }

    @Bean
    public SecurityProblemHandler securityProblemHandler(JsonMapper jsonMapper) {
        return new SecurityProblemHandler(jsonMapper);
    }

    @Bean
    public ServiceSecurity serviceSecurity(SecurityProblemHandler securityProblemHandler) {
        return new ServiceSecurity(securityProblemHandler);
    }

    @Bean
    public WebMvcConfigurer currentUserWebMvcConfigurer() {
        return new WebMvcConfigurer() {
            @Override
            public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
                resolvers.add(new CurrentUserArgumentResolver());
            }
        };
    }

    @Bean
    @ConditionalOnProperty("security.service-client.client-id")
    public ServiceTokenInterceptor serviceTokenInterceptor(ServiceClientProperties properties, Clock clock) {
        ServiceTokenProvider provider = new ServiceTokenProvider(
                RestClients.create(properties.identityUrl(), Duration.ofSeconds(2), Duration.ofSeconds(5)),
                properties.clientId(), properties.clientSecret(), clock);
        return new ServiceTokenInterceptor(provider);
    }
}
