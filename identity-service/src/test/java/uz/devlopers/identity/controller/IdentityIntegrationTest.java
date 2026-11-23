package uz.devlopers.identity.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import uz.devlopers.identity.TestcontainersConfiguration;

/** Real PostgreSQL, real RS256 tokens: every request below goes through the real JWT checks. */
@SpringBootTest(properties = {
        "identity.scheduling.enabled=false",
        // reuse of a used refresh token is checked right away in these tests
        "identity.refresh-reuse-grace=PT0S",
        "identity.admin.email=Admin@Example.com",
        "identity.admin.password=admin-password-1",
        "identity.service-clients.booking-service=booking-secret-for-tests"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class IdentityIntegrationTest {

    private static final String PASSWORD = "secret-password";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Test
    void registerLoginAndReadOwnProfile() throws Exception {
        String email = randomEmail();
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(credentials("  " + email.toUpperCase() + " ", PASSWORD)))
                .andExpect(status().isBadRequest()); // spaces are not a valid e-mail

        String registered = register(email, PASSWORD)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.roles[0]").value("USER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String userId = JsonPath.read(registered, "$.id");

        // e-mail is case-insensitive
        String tokens = login(email.toUpperCase(), PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(jsonPath("$.refreshExpiresIn").value(Duration.ofDays(30).toSeconds()))
                .andReturn().getResponse().getContentAsString();

        mockMvc.perform(get("/api/users/me").header("Authorization", "Bearer " + JsonPath.read(tokens, "$.accessToken")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(userId))
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void duplicateEmailAndBadPasswordsAreRejected() throws Exception {
        String email = randomEmail();
        register(email, PASSWORD).andExpect(status().isCreated());
        register(email.toUpperCase(), PASSWORD)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_REGISTERED"));
        register(randomEmail(), "short")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        // 30 Cyrillic letters = 60 bytes is fine, 40 letters = 80 bytes is more than BCrypt can use
        register(randomEmail(), "я".repeat(30)).andExpect(status().isCreated());
        register(randomEmail(), "я".repeat(40))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PASSWORD_TOO_LONG"));
    }

    @Test
    void wrongPasswordAndUnknownEmailGiveTheSameAnswer() throws Exception {
        String email = randomEmail();
        register(email, PASSWORD).andExpect(status().isCreated());
        login(email, "wrong-password")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        login(randomEmail(), PASSWORD)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void refreshRotatesTokenAndReuseRevokesTheWholeFamily() throws Exception {
        String email = randomEmail();
        register(email, PASSWORD);
        String first = JsonPath.read(login(email, PASSWORD).andReturn().getResponse().getContentAsString(),
                "$.refreshToken");

        // the client still sends its expired access token: /api/auth/** ignores it
        Instant past = Instant.now().minus(Duration.ofHours(1));
        String expiredAccess = sign(jwtEncoder, claims -> claims.issuedAt(past.minusSeconds(60)).expiresAt(past));
        String second = JsonPath.read(mockMvc.perform(post("/api/auth/refresh")
                        .header("Authorization", "Bearer " + expiredAccess)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + first + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.refreshToken");
        assertThat(second).isNotEqualTo(first);

        // the old token is used again (somebody stole it): rejected, and the new token stops working too
        refresh(first).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
        refresh(second).andExpect(status().isUnauthorized());

        // a new login still works
        login(email, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void logoutRevokesRefreshToken() throws Exception {
        String email = randomEmail();
        register(email, PASSWORD);
        String refreshToken = JsonPath.read(login(email, PASSWORD).andReturn().getResponse().getContentAsString(),
                "$.refreshToken");
        logout(refreshToken).andExpect(status().isNoContent());
        logout(refreshToken).andExpect(status().isNoContent());
        logout("unknown-token").andExpect(status().isNoContent());
        refresh(refreshToken).andExpect(status().isUnauthorized());
    }

    @Test
    void webClientsGetTheRefreshTokenOnlyInAnHttpOnlyCookie() throws Exception {
        String email = randomEmail();
        register(email, PASSWORD);
        var login = mockMvc.perform(post("/api/auth/login").header("X-Refresh-Mode", "cookie")
                        .contentType(MediaType.APPLICATION_JSON).content(credentials(email, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").exists())
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andReturn().getResponse();
        String setCookie = login.getHeader("Set-Cookie");
        assertThat(setCookie).contains("chipta_refresh=", "HttpOnly", "SameSite=Strict", "Path=/api/auth", "Secure");
        String first = login.getCookie("chipta_refresh").getValue();

        // without the header the cookie is ignored (protection against cross-site requests)
        mockMvc.perform(post("/api/auth/refresh").cookie(new jakarta.servlet.http.Cookie("chipta_refresh", first)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));

        var refreshed = mockMvc.perform(post("/api/auth/refresh").header("X-Refresh-Mode", "cookie")
                        .cookie(new jakarta.servlet.http.Cookie("chipta_refresh", first)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andReturn().getResponse();
        String second = refreshed.getCookie("chipta_refresh").getValue();
        assertThat(second).isNotEqualTo(first);

        // a reused cookie is rejected and removed
        var reused = mockMvc.perform(post("/api/auth/refresh").header("X-Refresh-Mode", "cookie")
                        .cookie(new jakarta.servlet.http.Cookie("chipta_refresh", first)))
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse();
        assertThat(reused.getHeader("Set-Cookie")).contains("Max-Age=0");

        // logout reads the cookie and clears it
        var logout = mockMvc.perform(post("/api/auth/logout").header("X-Refresh-Mode", "cookie")
                        .cookie(new jakarta.servlet.http.Cookie("chipta_refresh", second)))
                .andExpect(status().isNoContent())
                .andReturn().getResponse();
        assertThat(logout.getHeader("Set-Cookie")).contains("Max-Age=0");
    }

    @Test
    void onlyAdminCanChangeRolesAndNewRolesComeWithRefresh() throws Exception {
        String email = randomEmail();
        String userId = JsonPath.read(register(email, PASSWORD).andReturn().getResponse().getContentAsString(), "$.id");
        String userTokens = login(email, PASSWORD).andReturn().getResponse().getContentAsString();
        String userAccess = JsonPath.read(userTokens, "$.accessToken");

        updateRoles(userId, userAccess, "[\"ORGANIZER\"]")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        // the admin was created at startup from identity.admin.* (e-mail stored in lower case)
        String adminTokens = login("admin@example.com", "admin-password-1")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String adminAccess = JsonPath.read(adminTokens, "$.accessToken");
        updateRoles(userId, adminAccess, "[\"ORGANIZER\"]")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles.length()").value(2));

        String refreshed = refresh(JsonPath.read(userTokens, "$.refreshToken"))
                .andReturn().getResponse().getContentAsString();
        List<String> roles = JsonPath.read(decodePayload(JsonPath.read(refreshed, "$.accessToken")), "$.roles");
        assertThat(roles).containsExactly("ORGANIZER", "USER");

        String adminId = JsonPath.read(mockMvc.perform(get("/api/users/me")
                .header("Authorization", "Bearer " + adminAccess)).andReturn().getResponse().getContentAsString(), "$.id");
        updateRoles(adminId, adminAccess, "[\"USER\"]")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CANNOT_REMOVE_OWN_ADMIN"));
        updateRoles(UUID.randomUUID().toString(), adminAccess, "[\"USER\"]")
                .andExpect(status().isNotFound());
        updateRoles(userId, adminAccess, "[\"SUPERUSER\"]").andExpect(status().isBadRequest());
    }

    @Test
    void serviceTokenNeedsCorrectSecret() throws Exception {
        String body = mockMvc.perform(serviceToken("booking-service", "booking-secret-for-tests"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiresIn").value(300))
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String payload = decodePayload(JsonPath.read(body, "$.accessToken"));
        assertThat((String) JsonPath.read(payload, "$.sub")).isEqualTo("service:booking-service");
        List<String> roles = JsonPath.read(payload, "$.roles");
        assertThat(roles).containsExactly("SERVICE");

        mockMvc.perform(serviceToken("booking-service", "wrong"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CLIENT"));
        // configured without a secret -> disabled
        mockMvc.perform(serviceToken("payment-service", "anything")).andExpect(status().isUnauthorized());
    }

    @Test
    void jwksPublishesOnlyThePublicKey() throws Exception {
        String jwks = mockMvc.perform(get("/.well-known/jwks.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keys[0].kty").value("RSA"))
                .andExpect(jsonPath("$.keys[0].alg").value("RS256"))
                .andExpect(jsonPath("$.keys[0].kid").exists())
                .andExpect(jsonPath("$.keys[0].d").doesNotExist())
                .andExpect(jsonPath("$.keys[0].p").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String kid = JsonPath.read(jwks, "$.keys[0].kid");

        String email = randomEmail();
        register(email, PASSWORD);
        String access = JsonPath.read(login(email, PASSWORD).andReturn().getResponse().getContentAsString(),
                "$.accessToken");
        String header = new String(java.util.Base64.getUrlDecoder().decode(access.split("\\.")[0]));
        assertThat((String) JsonPath.read(header, "$.kid")).isEqualTo(kid);
        assertThat((String) JsonPath.read(header, "$.alg")).isEqualTo("RS256");
    }

    @Test
    void badTokensAreRejected() throws Exception {
        String email = randomEmail();
        String userId = JsonPath.read(register(email, PASSWORD).andReturn().getResponse().getContentAsString(), "$.id");

        me(null).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        me("not-a-jwt").andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_TOKEN"));

        // control: a correct token made the same way is accepted
        me(sign(jwtEncoder, claims -> claims.subject(userId))).andExpect(status().isOk());

        // forged: signed with another RSA key
        RSAKey otherKey = new RSAKeyGenerator(2048).keyID("attacker").generate();
        JwtEncoder attacker = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(otherKey)));
        me(sign(attacker, claims -> claims.subject(userId)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));

        Instant past = Instant.now().minus(Duration.ofHours(1));
        me(sign(jwtEncoder, claims -> claims.subject(userId).issuedAt(past.minusSeconds(60)).expiresAt(past)))
                .andExpect(status().isUnauthorized());
        me(sign(jwtEncoder, claims -> claims.subject(userId).issuer("someone-else")))
                .andExpect(status().isUnauthorized());
        me(sign(jwtEncoder, claims -> claims.subject(userId).audience(List.of("other-api"))))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer error=\"invalid_token\""));
    }

    // ---- helpers ----

    /** Valid claims by default; the test changes one of them. */
    private static String sign(JwtEncoder encoder, Consumer<JwtClaimsSet.Builder> change) {
        Instant now = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer("ticket-booking-identity")
                .audience(List.of("ticket-booking-api"))
                .subject("x")
                .issuedAt(now)
                .expiresAt(now.plus(Duration.ofMinutes(5)))
                .claim("roles", List.of("USER"));
        change.accept(claims);
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.RS256).build(),
                claims.build())).getTokenValue();
    }

    private ResultActions me(String token) throws Exception {
        var request = get("/api/users/me");
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return mockMvc.perform(request);
    }

    private ResultActions register(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(credentials(email, password)));
    }

    private ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(credentials(email, password)));
    }

    private ResultActions refresh(String refreshToken) throws Exception {
        return mockMvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + refreshToken + "\"}"));
    }

    private ResultActions logout(String refreshToken) throws Exception {
        return mockMvc.perform(post("/api/auth/logout").contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + refreshToken + "\"}"));
    }

    private ResultActions updateRoles(String userId, String accessToken, String roles) throws Exception {
        return mockMvc.perform(put("/api/users/{id}/roles", userId)
                .header("Authorization", "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"roles\":" + roles + "}"));
    }

    private static org.springframework.test.web.servlet.RequestBuilder serviceToken(String clientId, String secret) {
        return post("/internal/auth/token").contentType(MediaType.APPLICATION_JSON)
                .content("{\"clientId\":\"" + clientId + "\",\"clientSecret\":\"" + secret + "\"}");
    }

    private static String credentials(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    private static String decodePayload(String jwt) {
        return new String(java.util.Base64.getUrlDecoder().decode(jwt.split("\\.")[1]));
    }

    private static String randomEmail() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }
}
