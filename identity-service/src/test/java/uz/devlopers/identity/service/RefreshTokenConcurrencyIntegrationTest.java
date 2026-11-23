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
import uz.devlopers.identity.dto.RegisterRequest;

/** The same refresh token sent 20 times in parallel: exactly one rotation succeeds. */
@SpringBootTest(properties = "identity.scheduling.enabled=false")
@Import(TestcontainersConfiguration.class)
class RefreshTokenConcurrencyIntegrationTest {

    private static final int THREADS = 20;

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Autowired
    private AuthService authService;

    @Test
    void onlyOneParallelRefreshWins() throws Exception {
        UUID userId = authService.register(
                new RegisterRequest("race-" + UUID.randomUUID() + "@example.com", "secret-password")).id();
        String token = refreshTokenService.startFamily(userId);

        CountDownLatch start = new CountDownLatch(1);
        List<Optional<RefreshTokenService.Rotation>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(THREADS)) {
            List<Future<Optional<RefreshTokenService.Rotation>>> futures = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return refreshTokenService.rotate(token);
                }));
            }
            start.countDown();
            for (Future<Optional<RefreshTokenService.Rotation>> future : futures) {
                results.add(future.get());
            }
        }
        assertThat(results.stream().filter(Optional::isPresent).count()).isEqualTo(1);
        // the losers looked like a reuse, so the family (including the winner's new token) is revoked
        String winnerToken = results.stream().flatMap(Optional::stream).findFirst().orElseThrow().newToken();
        assertThat(refreshTokenService.rotate(winnerToken)).isEmpty();
    }
}
