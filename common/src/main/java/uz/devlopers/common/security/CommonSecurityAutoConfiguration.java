package uz.devlopers.common.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import io.micrometer.observation.ObservationRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.databind.json.JsonMapper;
import uz.devlopers.common.client.RestClients;
import uz.devlopers.common.config.SecretChecks;

/**
 * Security beans shared by all MVC services: JWT checking with the public keys of identity-service
 * (JWKS), Problem Details for 401/403, the {@link CurrentUser} parameter and the service token client.
 */
@AutoConfiguration
@EnableConfigurationProperties({JwtProperties.class, ServiceClientProperties.class})
public class CommonSecurityAutoConfiguration {

    /**
     * Checks the RS256 signature with keys from identity-service ({@link JwksKeySource}: cached,
     * downloaded again at most twice per 30 s), plus exp, iss and aud. identity-service declares its own decoder.
     */
    @Bean
    @ConditionalOnMissingBean
    public JwtDecoder jwtDecoder(JwtProperties properties) {
        DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
        processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256,
                JwksKeySource.create(properties.jwkSetUri(), properties.connectTimeout(), properties.readTimeout())));
        // claims are checked by Spring's validator below, not by Nimbus
        processor.setJWTClaimsSetVerifier((claims, context) -> { });
        NimbusJwtDecoder decoder = new NimbusJwtDecoder(processor);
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
    public ServiceTokenInterceptor serviceTokenInterceptor(ServiceClientProperties properties, Clock clock,
                                                           ObjectProvider<ObservationRegistry> observationRegistry) {
        SecretChecks.requireStrongSecret("security.service-client.client-secret (SERVICE_CLIENT_SECRET)",
                properties.clientSecret());
        ServiceTokenProvider provider = new ServiceTokenProvider(
                RestClients.create(properties.identityUrl(), Duration.ofSeconds(2), Duration.ofSeconds(5),
                        observationRegistry.getIfAvailable(() -> ObservationRegistry.NOOP)),
                properties.clientId(), properties.clientSecret(), clock);
        return new ServiceTokenInterceptor(provider);
    }
}
