package uz.devlopers.common.security;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.util.List;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;

/**
 * MockMvc helpers for tests of the services: act as a user with given roles, or as another service.
 * The JWT signature is not checked in these tests (that is tested in identity-service and the gateway);
 * the roles go through the same converter as in production.
 */
public final class TestJwts {

    private TestJwts() {
    }

    public static JwtRequestPostProcessor user(String userId, String... roles) {
        List<String> roleList = roles.length == 0 ? List.of(Roles.USER) : List.of(roles);
        return jwt()
                .jwt(token -> token.subject(userId).claim(Roles.CLAIM, roleList))
                .authorities(JwtRoles.authoritiesConverter());
    }

    public static JwtRequestPostProcessor service(String serviceName) {
        return jwt()
                .jwt(token -> token.subject(ServiceSecurity.SERVICE_SUBJECT_PREFIX + serviceName).claim(Roles.CLAIM, List.of(Roles.SERVICE)))
                .authorities(JwtRoles.authoritiesConverter());
    }
}
