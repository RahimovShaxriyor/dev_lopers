package uz.devlopers.gateway.security;

import com.nimbusds.jose.jwk.JWKMatcher;
import com.nimbusds.jose.jwk.JWKSelector;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.security.oauth2.server.resource.web.server.authentication.ServerBearerTokenAuthenticationConverter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.authentication.ServerAuthenticationConverter;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import uz.devlopers.gateway.exception.ProblemResponses;
import uz.devlopers.gateway.filter.RateLimits;

/**
 * First line of defence: the gateway checks the access token (RS256 signature, exp, iss, aud) before
 * a request reaches any service. Role checks are done by the services themselves (they check the
 * token again - defence in depth).
 * <ul>
 *   <li>open: /api/auth/** (login, registration), GET of events and seats, health;</li>
 *   <li>every other /api/** request needs a valid token;</li>
 *   <li>other paths are not routed at all and get 404.</li>
 * </ul>
 * A request that carries an invalid token is rejected with 401 even on an open path, except /api/auth/**,
 * where the Authorization header is ignored.
 */
@Configuration
@EnableConfigurationProperties(GatewayJwtProperties.class)
public class SecurityConfig {

    public static final String ROLES_CLAIM = "roles";

    @Bean
    public SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http, ProblemResponses problems) {
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .requestCache(ServerHttpSecurity.RequestCacheSpec::disable)
                .authorizeExchange(rules -> rules
                        .pathMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .pathMatchers("/api/auth/**").permitAll()
                        .pathMatchers(HttpMethod.GET, "/api/events", "/api/events/**", "/api/seats", "/api/seats/**")
                        .permitAll()
                        .pathMatchers("/api/**").authenticated()
                        .anyExchange().permitAll())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .bearerTokenConverter(ignoreTokenOnAuthEndpoints())
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(authenticationConverter()))
                        .authenticationEntryPoint((exchange, e) -> {
                            boolean invalidToken = e instanceof InvalidBearerTokenException;
                            exchange.getResponse().getHeaders().set("WWW-Authenticate",
                                    invalidToken ? "Bearer error=\"invalid_token\"" : "Bearer");
                            return problems.write(exchange, HttpStatus.UNAUTHORIZED,
                                    invalidToken ? "INVALID_TOKEN" : "UNAUTHORIZED",
                                    invalidToken ? "Access token is invalid or expired" : "Authentication required");
                        })
                        .accessDeniedHandler((exchange, e) -> problems.write(exchange, HttpStatus.FORBIDDEN,
                                "FORBIDDEN", "Not enough permissions for this operation")))
                .build();
    }

    /**
     * Public keys come from identity-service ({@link JwksKeySource}: cached, downloaded again at most twice per 30 s).
     * The download is blocking, so it runs on the bounded elastic scheduler, not on a Netty event loop thread.
     */
    @Bean
    public ReactiveJwtDecoder reactiveJwtDecoder(GatewayJwtProperties properties) {
        JwksKeySource keys = JwksKeySource.create(properties.jwkSetUri(), properties.connectTimeout(),
                properties.readTimeout());
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder
                .withJwkSource(jwt -> Mono.fromCallable(() -> keys.get(
                                new JWKSelector(JWKMatcher.forJWSHeader(jwt.getHeader())), null))
                        .subscribeOn(Schedulers.boundedElastic())
                        .flatMapMany(Flux::fromIterable))
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .build();
        // the same checks as common/JwtValidation in the services: exp/nbf, iss, exp present, aud
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(properties.issuer()),
                new JwtClaimValidator<Instant>(JwtClaimNames.EXP, Objects::nonNull),
                new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
                        aud -> aud != null && aud.contains(properties.audience()))));
        return decoder;
    }

    /**
     * Login, registration, refresh and logout do not use the access token. A client that still sends its
     * expired access token to /api/auth/refresh must get new tokens, not 401.
     */
    private static ServerAuthenticationConverter ignoreTokenOnAuthEndpoints() {
        ServerBearerTokenAuthenticationConverter bearer = new ServerBearerTokenAuthenticationConverter();
        return exchange -> RateLimits.isAuthApi(exchange)
                ? Mono.empty()
                : bearer.convert(exchange);
    }

    private static Converter<Jwt, Mono<AbstractAuthenticationToken>> authenticationConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName(ROLES_CLAIM);
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return new ReactiveJwtAuthenticationConverterAdapter(converter);
    }
}
