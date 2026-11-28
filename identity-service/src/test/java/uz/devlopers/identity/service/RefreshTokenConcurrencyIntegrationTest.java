package uz.devlopers.identity.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import uz.devlopers.identity.TestcontainersConfiguration;
import uz.devlopers.identity.config.IdentityProperties;
import uz.devlopers.identity.dto.RegisterRequest;
import uz.devlopers.identity.repository.RefreshTokenRepository;

/**
 * The same refresh token sent several times at the same moment:
 * with no grace exactly one rotation succeeds (the rest looks like theft); within the grace (several tabs
 * of one browser) up to 1 + refresh-grace-max-reuses (2) requests get their own new token and the session stays
 * alive, and a storm of 20 is treated as theft.
 */
@SpringBootTest(properties = {"identity.scheduling.enabled=false", "identity.refresh-reuse-grace=PT0S"})
@Import(TestcontainersConfiguration.class)
class RefreshTokenConcurrencyIntegrationTest {

    private static final int THREADS = 20;

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Autowired
    private AuthService authService;

    @Autowired
    private RefreshTokenRepository repository;

    @Autowired
    private IdentityProperties properties;

    @Autowired
    private uz.devlopers.identity.audit.AuditService auditService;

    @Test
    void onlyOneParallelRefreshWins() throws Exception {
        UUID userId = newUser();
        String token = refreshTokenService.startFamily(userId);
        List<Optional<RefreshTokenService.Rotation>> results = refreshInParallel(refreshTokenService, token, THREADS);
        assertThat(results.stream().filter(Optional::isPresent).count()).isEqualTo(1);
        // the losers looked like a reuse, so the family (including the winner's new token) is revoked
        String winnerToken = results.stream().flatMap(Optional::stream).findFirst().orElseThrow().newToken();
        assertThat(refreshTokenService.rotate(winnerToken)).isEmpty();
    }

    @Test
    void withinTheGraceThreeParallelRefreshesOfOneBrowserAllSucceed() throws Exception {
        RefreshTokenService withGrace = withGrace();
        String token = withGrace.startFamily(newUser());
        List<Optional<RefreshTokenService.Rotation>> results = refreshInParallel(withGrace, token, 3);
        assertThat(results).allMatch(Optional::isPresent);
        // every tab got a working token: the session is still alive
        for (Optional<RefreshTokenService.Rotation> result : results) {
            assertThat(withGrace.rotate(result.orElseThrow().newToken())).isPresent();
        }
    }

    @Test
    void withinTheGraceAStormOfReusesIsTreatedAsTheft() throws Exception {
        RefreshTokenService withGrace = withGrace();
        String token = withGrace.startFamily(newUser());
        List<Optional<RefreshTokenService.Rotation>> results = refreshInParallel(withGrace, token, THREADS);
        // the normal rotation + at most 2 extra tokens; the rest revoked the family, so none of them works
        assertThat(results.stream().filter(Optional::isPresent).count()).isBetween(1L, 3L);
        for (Optional<RefreshTokenService.Rotation> result : results) {
            result.ifPresent(rotation -> assertThat(withGrace.rotate(rotation.newToken())).isEmpty());
        }
    }

    private RefreshTokenService withGrace() {
        return new RefreshTokenService(repository, properties, auditService, java.time.Clock.systemUTC(),
                java.time.Duration.ofSeconds(5));
    }

    private UUID newUser() {
        return authService.register(
                new RegisterRequest("race-" + UUID.randomUUID() + "@example.com", "secret-password")).id();
    }

    private static List<Optional<RefreshTokenService.Rotation>> refreshInParallel(RefreshTokenService service,
                                                                                String token, int threads)
            throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Optional<RefreshTokenService.Rotation>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<Optional<RefreshTokenService.Rotation>>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return service.rotate(token);
                }));
            }
            start.countDown();
            for (Future<Optional<RefreshTokenService.Rotation>> future : futures) {
                results.add(future.get());
            }
        }
        return results;
    }
}
