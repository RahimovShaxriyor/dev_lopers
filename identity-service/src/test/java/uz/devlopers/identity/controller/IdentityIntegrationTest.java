package uz.devlopers.identity.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;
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
import uz.devlopers.identity.audit.AuditService;
import uz.devlopers.identity.config.IdentityProperties;
import uz.devlopers.identity.entity.User;
import uz.devlopers.identity.entity.UserStatus;
import uz.devlopers.identity.repository.UserRepository;
import uz.devlopers.identity.service.AdminBootstrap;
import uz.devlopers.identity.service.AuthService;
import uz.devlopers.identity.service.PasswordPolicy;

/** Real PostgreSQL, real RS256 tokens: every request below goes through the real JWT checks. */
@SpringBootTest(properties = {
        "identity.scheduling.enabled=false",
        // reuse of a used refresh token is checked right away in these tests
        "identity.refresh-reuse-grace=PT0S",
        "identity.admin.email=Admin@Example.com",
        "identity.admin.password=admin-password-1",
        "identity.service-clients.booking-service=booking-secret-for-tests-0123456789abcdef"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class IdentityIntegrationTest {

    private static final String PASSWORD = "secret-password";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private IdentityProperties identityProperties;

    @Autowired
    private AuthService authService;

    @Autowired
    private AuditService auditService;

    @Autowired
    private PasswordPolicy passwordPolicy;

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
    void bootstrapAdminMustChangeThePasswordBeforeUsingTheApi() throws Exception {
        String email = "boot-" + UUID.randomUUID() + "@example.com";
        IdentityProperties withAdmin = new IdentityProperties(identityProperties.accessTokenTtl(),
                identityProperties.refreshTokenTtl(), identityProperties.serviceTokenTtl(),
                identityProperties.privateKeyFile(), identityProperties.refreshFamilyMaxAge(),
                identityProperties.refreshGraceMaxReuses(), identityProperties.loginLockout(),
                new IdentityProperties.Admin(email, "bootstrap-password-1"), identityProperties.serviceClients());
        new AdminBootstrap(withAdmin, userRepository, authService, auditService, passwordPolicy).run(null);
        assertThat(userRepository.findByEmail(email).orElseThrow().isMustChangePassword()).isTrue();

        String tokens = login(email, "bootstrap-password-1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mustChangePassword").value(true))
                .andReturn().getResponse().getContentAsString();
        String access = JsonPath.read(tokens, "$.accessToken");
        assertThat((Boolean) JsonPath.read(decodePayload(access), "$.pwd_change_required")).isTrue();

        // only /api/users/me and change-password work; the ADMIN role does not help
        me(access).andExpect(status().isOk()).andExpect(jsonPath("$.mustChangePassword").value(true));
        audit(access, "size=1")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
        updateRoles(UUID.randomUUID().toString(), access, "[\"USER\"]")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
        // a refresh reads the flag again: still required
        String refreshed = refresh(JsonPath.read(tokens, "$.refreshToken"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mustChangePassword").value(true))
                .andReturn().getResponse().getContentAsString();
        String refreshedAccess = JsonPath.read(refreshed, "$.accessToken");

        // the password from .env cannot simply be kept
        changePassword(refreshedAccess, "bootstrap-password-1", "bootstrap-password-1")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PASSWORD_UNCHANGED"));
        String changed = changePassword(refreshedAccess, "bootstrap-password-1", "a-new-admin-password-1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mustChangePassword").value(false))
                .andReturn().getResponse().getContentAsString();
        String newAccess = JsonPath.read(changed, "$.accessToken");
        assertThat(decodePayload(newAccess)).doesNotContain("pwd_change_required");
        audit(newAccess, "size=1").andExpect(status().isOk());
        me(newAccess).andExpect(jsonPath("$.mustChangePassword").value(false));
        // the old token still carries the claim until it expires: still refused
        audit(access, "size=1").andExpect(status().isForbidden());
    }

    @Test
    void refusedNewPasswordsWithTheRightCurrentOneDoNotLockTheAccount() throws Exception {
        String email = randomEmail();
        register(email, PASSWORD).andExpect(status().isCreated());
        String access = JsonPath.read(login(email, PASSWORD).andReturn().getResponse().getContentAsString(), "$.accessToken");
        for (int i = 0; i < 6; i++) {
            changePassword(access, PASSWORD, i % 2 == 0 ? PASSWORD : "password1")
                    .andExpect(status().isBadRequest());
        }
        login(email, PASSWORD).andExpect(status().isOk());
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
        String adminTokens = adminTokens();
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
        String body = mockMvc.perform(serviceToken("booking-service", "booking-secret-for-tests-0123456789abcdef"))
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

    // ---- identity hardening (stage 5) ----

    @Test
    void blockedUserCannotLogInOrRefreshAndUnblockRestoresLogin() throws Exception {
        String email = randomEmail();
        String userId = JsonPath.read(register(email, PASSWORD).andReturn().getResponse().getContentAsString(), "$.id");
        String userTokens = login(email, PASSWORD).andReturn().getResponse().getContentAsString();
        String adminAccess = adminAccess();

        block(userId, JsonPath.read(userTokens, "$.accessToken")).andExpect(status().isForbidden());
        block(userId, adminAccess)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("BLOCKED"));
        block(userId, adminAccess).andExpect(status().isOk()); // twice is fine

        login(email, PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_BLOCKED"));
        // the block is told only to somebody who knows the password
        login(email, "wrong-password")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        // the block revoked every session
        refresh(JsonPath.read(userTokens, "$.refreshToken"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));

        String adminId = JsonPath.read(me(adminAccess).andReturn().getResponse().getContentAsString(), "$.id");
        block(adminId, adminAccess)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CANNOT_BLOCK_SELF"));

        mockMvc.perform(post("/api/users/{id}/unblock", userId).header("Authorization", "Bearer " + adminAccess))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        login(email, PASSWORD).andExpect(status().isOk());
        audit(adminAccess, "action=USER_BLOCKED&actor=" + adminId)
                .andExpect(jsonPath("$.items[*].targetId", hasItem(userId)));
        audit(adminAccess, "action=USER_UNBLOCKED&actor=" + adminId)
                .andExpect(jsonPath("$.items[*].targetId", hasItem(userId)));
    }

    @Test
    void refreshThatRacedWithTheBlockIsRefused() throws Exception {
        String email = randomEmail();
        String userId = JsonPath.read(register(email, PASSWORD).andReturn().getResponse().getContentAsString(), "$.id");
        String refreshToken = JsonPath.read(login(email, PASSWORD).andReturn().getResponse().getContentAsString(),
                "$.refreshToken");
        // the status changed but the families were not revoked yet (another request in between)
        var user = userRepository.findById(UUID.fromString(userId)).orElseThrow();
        user.setStatus(UserStatus.BLOCKED);
        userRepository.saveAndFlush(user);

        refresh(refreshToken)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_BLOCKED"));
    }

    @Test
    void fiveWrongPasswordsLockTheEmailAndUnknownEmailsGetTheSameAnswer() throws Exception {
        String email = randomEmail();
        register(email, PASSWORD).andExpect(status().isCreated());
        String unknown = randomEmail();
        for (int i = 0; i < 5; i++) {
            login(email, "wrong-password-" + i).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
            login(unknown, "wrong-password-" + i).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        }
        // locked: even the right password is refused, and the answer is the same for the unknown e-mail
        String known = login(email, PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"))
                .andReturn().getResponse().getContentAsString();
        String other = login(unknown, PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"))
                .andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(known, "$.detail")).isEqualTo(JsonPath.read(other, "$.detail"));

        // another account is not affected; a successful login clears the count
        String second = randomEmail();
        register(second, PASSWORD);
        for (int i = 0; i < 4; i++) {
            login(second, "wrong").andExpect(status().isUnauthorized());
        }
        login(second, PASSWORD).andExpect(status().isOk());
        for (int i = 0; i < 4; i++) {
            login(second, "wrong").andExpect(status().isUnauthorized());
        }
        login(second, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void roleChangesAreAuditedAndADowngradeEndsTheSessions() throws Exception {
        String email = randomEmail();
        String userId = JsonPath.read(register(email, PASSWORD).andReturn().getResponse().getContentAsString(), "$.id");
        String adminAccess = adminAccess();
        String adminId = JsonPath.read(me(adminAccess).andReturn().getResponse().getContentAsString(), "$.id");
        updateRoles(userId, adminAccess, "[\"ORGANIZER\"]").andExpect(status().isOk());

        String organizerTokens = login(email, PASSWORD).andReturn().getResponse().getContentAsString();
        // an upgrade keeps the sessions (tested above); taking a role away ends them
        updateRoles(userId, adminAccess, "[\"USER\"]").andExpect(status().isOk());
        refresh(JsonPath.read(organizerTokens, "$.refreshToken")).andExpect(status().isUnauthorized());

        audit(adminAccess, "action=ROLES_CHANGED&actor=" + adminId + "&size=100")
                .andExpect(status().isOk())
                // upgrade: nothing revoked; downgrade: the organizer's session revoked
                .andExpect(jsonPath("$.items[?(@.targetId == '" + userId + "')].details.revokedTokens", hasItems(0, 1)))
                .andExpect(jsonPath("$.items[?(@.targetId == '" + userId + "')].details.from[*]", hasItem("ORGANIZER")))
                .andExpect(jsonPath("$.items[0].actorId").value(adminId))
                .andExpect(jsonPath("$.items[0].targetType").value("USER"))
                .andExpect(jsonPath("$.items[0].createdAt").exists())
                .andExpect(jsonPath("$.totalElements").isNumber());
        // the admin created at startup is in the log too
        audit(adminAccess, "action=ADMIN_BOOTSTRAP")
                .andExpect(jsonPath("$.items[0].targetId").value(adminId))
                .andExpect(jsonPath("$.items[0].actorId").doesNotExist());

        // only for admins; a bad filter gets a fixed text, the parameter name is in "errors"
        String userAccess = JsonPath.read(login(email, PASSWORD).andReturn().getResponse().getContentAsString(),
                "$.accessToken");
        audit(userAccess, "").andExpect(status().isForbidden());
        audit(adminAccess, "actor=not-a-uuid")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.detail").value("A request parameter has an invalid value"))
                .andExpect(jsonPath("$.detail", not(containsString("java"))))
                .andExpect(jsonPath("$.errors.actor").exists());
        audit(adminAccess, "size=101").andExpect(status().isBadRequest());
    }

    @Test
    void anAdminWhoWasDemotedOrBlockedCannotUseTheOldTokenForAdminActions() throws Exception {
        String adminAccess = adminAccess();
        String email = randomEmail();
        String secondAdminId = JsonPath.read(register(email, PASSWORD).andReturn().getResponse().getContentAsString(),
                "$.id");
        updateRoles(secondAdminId, adminAccess, "[\"ADMIN\"]").andExpect(status().isOk());
        String secondAdmin = JsonPath.read(login(email, PASSWORD).andReturn().getResponse().getContentAsString(),
                "$.accessToken");
        String victimId = JsonPath.read(register(randomEmail(), PASSWORD).andReturn().getResponse()
                .getContentAsString(), "$.id");
        block(victimId, secondAdmin).andExpect(status().isOk()); // a real admin can

        // demoted: the access token still says ADMIN, the database does not
        updateRoles(secondAdminId, adminAccess, "[\"USER\"]").andExpect(status().isOk());
        String adminId = JsonPath.read(me(adminAccess).andReturn().getResponse().getContentAsString(), "$.id");
        block(adminId, secondAdmin)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        updateRoles(secondAdminId, secondAdmin, "[\"ADMIN\"]").andExpect(status().isForbidden());

        // blocked admin: ACCOUNT_BLOCKED for admin actions with the old token
        updateRoles(secondAdminId, adminAccess, "[\"ADMIN\"]").andExpect(status().isOk());
        String again = JsonPath.read(login(email, PASSWORD).andReturn().getResponse().getContentAsString(),
                "$.accessToken");
        block(secondAdminId, adminAccess).andExpect(status().isOk());
        mockMvc.perform(post("/api/users/{id}/unblock", victimId).header("Authorization", "Bearer " + again))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_BLOCKED"));
    }

    @Test
    void commonPasswordsAreRefused() throws Exception {
        for (String password : List.of("password1", "Qwerty123", "iloveyou1")) {
            register(randomEmail(), password)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("PASSWORD_TOO_COMMON"));
        }
    }

    @Test
    void changePasswordNeedsTheCurrentOneAndEndsEveryOtherSession() throws Exception {
        String email = randomEmail();
        String userId = JsonPath.read(register(email, PASSWORD).andReturn().getResponse().getContentAsString(), "$.id");
        String phone = login(email, PASSWORD).andReturn().getResponse().getContentAsString();
        String laptop = login(email, PASSWORD).andReturn().getResponse().getContentAsString();
        String access = JsonPath.read(laptop, "$.accessToken");

        changePassword(null, PASSWORD, "brand-new-password-7").andExpect(status().isUnauthorized());
        changePassword(access, "not-my-password", "brand-new-password-7")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CURRENT_PASSWORD"));
        changePassword(access, PASSWORD, "password1")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PASSWORD_TOO_COMMON"));
        changePassword(access, PASSWORD, "short")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PASSWORD_TOO_SHORT"));

        String fresh = changePassword(access, PASSWORD, "brand-new-password-7")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").exists())
                .andReturn().getResponse().getContentAsString();
        refresh(JsonPath.read(phone, "$.refreshToken")).andExpect(status().isUnauthorized());
        refresh(JsonPath.read(laptop, "$.refreshToken")).andExpect(status().isUnauthorized());
        refresh(JsonPath.read(fresh, "$.refreshToken")).andExpect(status().isOk()); // this device stays logged in
        login(email, PASSWORD).andExpect(status().isUnauthorized());
        login(email, "brand-new-password-7").andExpect(status().isOk());
        audit(adminAccess(), "action=PASSWORD_CHANGED&actor=" + userId)
                .andExpect(jsonPath("$.items[0].targetId").value(userId))
                .andExpect(jsonPath("$.items[0].details.revokedTokens").value(2));
    }

    @Test
    void wrongCurrentPasswordsCountTowardsTheLockout() throws Exception {
        String email = randomEmail();
        register(email, PASSWORD);
        String access = JsonPath.read(login(email, PASSWORD).andReturn().getResponse().getContentAsString(),
                "$.accessToken");
        for (int i = 0; i < 5; i++) {
            changePassword(access, "guess-" + i, "brand-new-password-7").andExpect(status().isBadRequest());
        }
        changePassword(access, PASSWORD, "brand-new-password-7")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));
        login(email, PASSWORD).andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));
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

    private String adminAccess() throws Exception {
        return JsonPath.read(adminTokens(), "$.accessToken");
    }

    /**
     * Tokens of the administrator created at startup from identity.admin.*. It must change the password first;
     * these tests are about other things, so the flag is simply cleared in the database (the forced change itself
     * is tested in bootstrapAdminMustChangeThePasswordBeforeUsingTheApi).
     */
    private String adminTokens() throws Exception {
        User admin = userRepository.findByEmail("admin@example.com").orElseThrow();
        if (admin.isMustChangePassword()) {
            admin.setMustChangePassword(false);
            userRepository.saveAndFlush(admin);
        }
        return login("admin@example.com", "admin-password-1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mustChangePassword").value(false))
                .andReturn().getResponse().getContentAsString();
    }

    private ResultActions block(String userId, String accessToken) throws Exception {
        return mockMvc.perform(post("/api/users/{id}/block", userId).header("Authorization", "Bearer " + accessToken));
    }

    private ResultActions audit(String accessToken, String query) throws Exception {
        return mockMvc.perform(get("/api/admin/audit?" + query).header("Authorization", "Bearer " + accessToken));
    }

    private ResultActions changePassword(String accessToken, String current, String next) throws Exception {
        var request = post("/api/auth/change-password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + next + "\"}");
        if (accessToken != null) {
            request.header("Authorization", "Bearer " + accessToken);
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
