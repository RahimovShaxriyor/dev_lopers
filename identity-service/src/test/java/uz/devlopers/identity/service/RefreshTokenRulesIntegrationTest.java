package uz.devlopers.identity.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import uz.devlopers.identity.MutableClock;
import uz.devlopers.identity.TestcontainersConfiguration;
import uz.devlopers.identity.audit.AuditService;
import uz.devlopers.identity.config.IdentityProperties;
import uz.devlopers.identity.dto.RegisterRequest;
import uz.devlopers.identity.entity.AuditAction;
import uz.devlopers.identity.entity.RefreshToken;
import uz.devlopers.identity.repository.AuditLogRepository;
import uz.devlopers.identity.repository.LoginFailureRepository;
import uz.devlopers.identity.repository.RefreshTokenRepository;

/** Grace reuse limit, absolute family life and the login lockout, with a clock the test moves by hand. */
@SpringBootTest(properties = "identity.scheduling.enabled=false")
@Import(TestcontainersConfiguration.class)
class RefreshTokenRulesIntegrationTest {

    @Autowired
    private RefreshTokenRepository repository;

    @Autowired
    private LoginFailureRepository loginFailures;

    @Autowired
    private AuditLogRepository auditLog;

    @Autowired
    private AuditService auditService;

    @Autowired
    private AuthService authService;

    @Autowired
    private IdentityProperties properties;

    private final MutableClock clock = new MutableClock(Instant.now());

    @Test
    void insideTheGraceAUsedTokenGivesAtMostTwoExtraTokensThenItIsTheft() {
        RefreshTokenService service = service(properties, Duration.ofSeconds(5));
        UUID userId = newUser();
        String first = service.startFamily(userId);
        String second = service.rotate(first).orElseThrow().newToken();
        assertThat(repository.findByTokenHash(RefreshTokenService.hash(first)).orElseThrow().getReplacedBy())
                .isEqualTo(repository.findByTokenHash(RefreshTokenService.hash(second)).orElseThrow().getId());

        clock.advance(Duration.ofSeconds(1));
        Optional<RefreshTokenService.Rotation> tab2 = service.rotate(first);
        Optional<RefreshTokenService.Rotation> tab3 = service.rotate(first);
        assertThat(tab2).isPresent();
        assertThat(tab3).isPresent();
        // a fourth holder of the same old token inside the grace: no more tokens, the family is revoked
        assertThat(service.rotate(first)).isEmpty();
        assertThat(service.rotate(second)).isEmpty();
        assertThat(service.rotate(tab2.get().newToken())).isEmpty();
        assertThat(auditLog.findAll()).anyMatch(entry -> entry.getAction().equals(AuditAction.REFRESH_TOKEN_REUSE.name())
                && entry.getTargetId().equals(userId.toString()));
    }

    @Test
    void afterTheGraceASecondUseIsTheft() {
        RefreshTokenService service = service(properties, Duration.ofSeconds(5));
        String first = service.startFamily(newUser());
        String second = service.rotate(first).orElseThrow().newToken();
        clock.advance(Duration.ofSeconds(6));
        assertThat(service.rotate(first)).isEmpty();
        assertThat(service.rotate(second)).isEmpty();
    }

    @Test
    void aFamilyEndsAtItsMaximumAgeHoweverOftenItIsRefreshed() {
        IdentityProperties shortFamily = new IdentityProperties(properties.accessTokenTtl(),
                properties.refreshTokenTtl(), properties.serviceTokenTtl(), properties.privateKeyFile(),
                Duration.ofHours(1), properties.refreshGraceMaxReuses(), properties.loginLockout(), properties.admin(),
                properties.serviceClients());
        RefreshTokenService service = service(shortFamily, Duration.ZERO);
        Instant login = clock.instant();
        String token = service.startFamily(newUser());

        clock.advance(Duration.ofMinutes(40));
        token = service.rotate(token).orElseThrow().newToken();
        RefreshToken stored = repository.findByTokenHash(RefreshTokenService.hash(token)).orElseThrow();
        assertThat(stored.getFamilyCreatedAt()).isEqualTo(login);
        // a 30-day token would outlive the family: its expiry is cut to the family end
        assertThat(stored.getExpiresAt()).isEqualTo(login.plus(Duration.ofHours(1)));

        clock.advance(Duration.ofMinutes(21));
        assertThat(service.rotate(token)).isEmpty();
        // too old is not theft: nothing was revoked
        assertThat(repository.existsByFamilyIdAndRevokedAtIsNotNull(stored.getFamilyId())).isFalse();
    }

    @Test
    void lockoutEndsAfterItsDurationAndTheCountStartsAgain() {
        LoginLockout lockout = new LoginLockout(loginFailures, properties, clock);
        String hash = LoginLockout.emailHash("lock-" + UUID.randomUUID() + "@example.com");
        for (int i = 1; i <= 5; i++) {
            assertThat(isLocked(lockout, hash)).as("attempt %d", i).isFalse();
        }
        assertThat(isLocked(lockout, hash)).isTrue(); // the 6th is refused without checking the password

        clock.advance(Duration.ofMinutes(16));
        assertThat(isLocked(lockout, hash)).isFalse(); // a fresh count after the lock
        for (int i = 2; i <= 5; i++) {
            assertThat(isLocked(lockout, hash)).isFalse();
        }
        assertThat(isLocked(lockout, hash)).isTrue();

        // attempts far apart are not "in a row"
        String slow = LoginLockout.emailHash("slow-" + UUID.randomUUID() + "@example.com");
        for (int i = 0; i < 10; i++) {
            assertThat(isLocked(lockout, slow)).isFalse();
            clock.advance(Duration.ofMinutes(16));
        }
    }

    @Test
    void parallelAttemptsGetOnlyFivePasswordChecks() throws Exception {
        LoginLockout lockout = new LoginLockout(loginFailures, properties, clock);
        String hash = LoginLockout.emailHash("storm-" + UUID.randomUUID() + "@example.com");
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        java.util.List<java.util.concurrent.Future<Boolean>> results = new java.util.ArrayList<>();
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(20)) {
            for (int i = 0; i < 20; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return !isLocked(lockout, hash);
                }));
            }
            start.countDown();
            long allowed = 0;
            for (var result : results) {
                allowed += result.get() ? 1 : 0;
            }
            assertThat(allowed).isEqualTo(5);
        }
    }

    /** One login attempt: false = the password would be checked, true = refused with ACCOUNT_LOCKED. */
    private static boolean isLocked(LoginLockout lockout, String hash) {
        try {
            lockout.beginAttempt(hash);
            return false;
        } catch (uz.devlopers.common.exception.ApiException e) {
            assertThat(e.getCode()).isEqualTo("ACCOUNT_LOCKED");
            return true;
        }
    }

    private RefreshTokenService service(IdentityProperties props, Duration grace) {
        return new RefreshTokenService(repository, props, auditService, clock, grace);
    }

    private UUID newUser() {
        return authService.register(
                new RegisterRequest("rules-" + UUID.randomUUID() + "@example.com", "secret-password")).id();
    }
}
