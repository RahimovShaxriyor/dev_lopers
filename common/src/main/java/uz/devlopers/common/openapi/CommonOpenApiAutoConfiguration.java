package uz.devlopers.common.openapi;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import uz.devlopers.common.security.CurrentUser;

/**
 * OpenAPI description of a service ({@code /v3/api-docs}). All descriptions are shown together in the
 * Swagger UI of the gateway ({@code /swagger-ui.html}).
 * <ul>
 *   <li>server "/" - "Try it out" sends requests to the gateway the UI was opened from;</li>
 *   <li>bearer JWT scheme - paste the access token once with "Authorize";</li>
 *   <li>{@link CurrentUser} comes from the token, so it is not shown as a request parameter;</li>
 *   <li>/internal/** controllers are marked {@code @Hidden}.</li>
 * </ul>
 */
@AutoConfiguration
public class CommonOpenApiAutoConfiguration {

    public static final String BEARER = "bearerAuth";

    static {
        SpringDocUtils.getConfig().addRequestWrapperToIgnore(CurrentUser.class);
    }

    @Bean
    @ConditionalOnMissingBean
    public OpenAPI openApi(@Value("${spring.application.name}") String serviceName) {
        return new OpenAPI()
                .info(new Info()
                        .title("Chipta API - " + serviceName)
                        .version("v1")
                        .description("Errors use RFC 9457 Problem Details with a stable `code` field. "
                                + "Money is in tiyin (integer), time is UTC ISO-8601."))
                .servers(List.of(new Server().url("/").description("API gateway")))
                .components(new Components().addSecuritySchemes(BEARER, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                        .description("Access token from POST /api/auth/login")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }
}
