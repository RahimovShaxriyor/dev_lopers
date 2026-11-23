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
 * The same refresh token sent 20 times at the same moment:
 * with no grace exactly one rotation succeeds (the rest looks like theft); within the grace (several tabs
 * of one browser) every request gets its own new token and the session stays alive.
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

    @Test
    void onlyOneParallelRefreshWins() throws Exception {
        UUID userId = newUser();
        String token = refreshTokenService.startFamily(userId);
        List<Optional<RefreshTokenService.Rotation>> results = refreshInParallel(refreshTokenService, token);
        assertThat(results.stream().filter(Optional::isPresent).count()).isEqualTo(1);
        // the losers looked like a reuse, so the family (including the winner's new token) is revoked
        String winnerToken = results.stream().flatMap(Optional::stream).findFirst().orElseThrow().newToken();
        assertThat(refreshTokenService.rotate(winnerToken)).isEmpty();
    }

    @Test
    void withinTheGraceParallelRefreshesOfOneBrowserAllSucceed() throws Exception {
        RefreshTokenService withGrace = new RefreshTokenService(repository, properties, java.time.Clock.systemUTC(),
                java.time.Duration.ofSeconds(5));
        String token = withGrace.startFamily(newUser());
        List<Optional<RefreshTokenService.Rotation>> results = refreshInParallel(withGrace, token);
        assertThat(results).allMatch(Optional::isPresent);
        // every tab got a working token: the session is still alive
        for (Optional<RefreshTokenService.Rotation> result : results) {
            assertThat(withGrace.rotate(result.orElseThrow().newToken())).isPresent();
        }
    }

    private UUID newUser() {
        return authService.register(
                new RegisterRequest("race-" + UUID.randomUUID() + "@example.com", "secret-password")).id();
    }

    private static List<Optional<RefreshTokenService.Rotation>> refreshInParallel(RefreshTokenService service,
                                                                                String token) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Optional<RefreshTokenService.Rotation>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(THREADS)) {
            List<Future<Optional<RefreshTokenService.Rotation>>> futures = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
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
