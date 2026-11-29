package uz.devlopers.seat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import uz.devlopers.common.security.CurrentUser;
import uz.devlopers.common.security.Roles;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.seat.TestcontainersConfiguration;
import uz.devlopers.seat.client.EventClient;
import uz.devlopers.seat.dto.CreateSeatsRequest;
import uz.devlopers.seat.dto.EventSummary;
import uz.devlopers.seat.dto.HoldSeatRequest;
import uz.devlopers.seat.dto.SeatItem;
import uz.devlopers.seat.entity.Seat;
import uz.devlopers.seat.entity.SeatStatus;
import uz.devlopers.seat.repository.SeatRepository;

/** Many users try to hold the same seat at the same moment: only one may win. */
@SpringBootTest(properties = {"seat.scheduling.enabled=false",
        "security.service-client.client-secret=test-service-secret-0123456789abcdef"})
@Import(TestcontainersConfiguration.class)
class SeatHoldConcurrencyIntegrationTest {

    private static final int USERS = 100;

    @Autowired
    private SeatService seatService;

    @Autowired
    private SeatRepository seatRepository;

    @MockitoBean
    private EventClient eventClient;

    private static final CurrentUser ORGANIZER = new CurrentUser("organizer-1", Set.of(Roles.USER, Roles.ORGANIZER));

    @Test
    void onlyOneOfConcurrentHoldsSucceeds() throws Exception {
        long eventId = 777_000_000L + System.nanoTime() % 1_000_000;
        when(eventClient.getEvent(anyLong())).thenReturn(
                new EventSummary(eventId, "PUBLISHED", Instant.now().plus(5, ChronoUnit.DAYS), "organizer-1"));
        Long seatId = seatService.createSeats(new CreateSeatsRequest(eventId, null,
                List.of(new SeatItem("A", 1, 1_000_000L))), ORGANIZER).getFirst().id();

        Instant heldUntil = Instant.now().plus(10, ChronoUnit.MINUTES);
        CountDownLatch startSignal = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();
        AtomicReference<UUID> winner = new AtomicReference<>();

        try (ExecutorService pool = Executors.newFixedThreadPool(USERS)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < USERS; i++) {
                UUID token = UUID.randomUUID();
                futures.add(pool.submit(() -> {
                    startSignal.await();
                    try {
                        seatService.hold(seatId, new HoldSeatRequest(token, heldUntil));
                        successes.incrementAndGet();
                        winner.set(token);
                    } catch (ConflictException e) {
                        conflicts.incrementAndGet();
                    }
                    return null;
                }));
            }
            startSignal.countDown(); // all threads start together
            for (Future<?> future : futures) {
                future.get();
            }
        }

        assertThat(successes.get()).isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(USERS - 1);
        Seat seat = seatRepository.findById(seatId).orElseThrow();
        assertThat(seat.getStatus()).isEqualTo(SeatStatus.HELD);
        assertThat(seat.getHoldToken()).isEqualTo(winner.get());
    }
}
