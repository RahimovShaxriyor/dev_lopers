package uz.devlopers.booking.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import uz.devlopers.booking.client.SeatClient;
import uz.devlopers.booking.client.SeatHold;
import uz.devlopers.booking.entity.Booking;
import uz.devlopers.booking.entity.BookingStatus;
import uz.devlopers.booking.mapper.BookingMapper;
import uz.devlopers.booking.repository.BookingRepository;
import uz.devlopers.common.exception.ServiceUnavailableException;

@ExtendWith(MockitoExtension.class)
class BookingServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-22T10:00:00Z");

    @Mock
    private BookingRepository bookingRepository;
    @Mock
    private SeatClient seatClient;
    @Mock
    private TransactionTemplate transactionTemplate;

    private BookingService bookingService;

    @BeforeEach
    void setUp() {
        bookingService = new BookingService(bookingRepository, new BookingMapper(), seatClient,
                transactionTemplate, Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(10), 10);
    }

    @Test
    void createHoldsSeatForConfiguredDuration() {
        UUID[] token = new UUID[1];
        when(seatClient.hold(eq(5L), any(), eq(NOW.plus(Duration.ofMinutes(10))))).thenAnswer(inv -> {
            token[0] = inv.getArgument(1);
            return new SeatHold(5L, 1L, 100L, "UZS", token[0], inv.getArgument(2));
        });
        when(transactionTemplate.execute(any())).thenAnswer(inv ->
                ((TransactionCallback<?>) inv.getArgument(0)).doInTransaction(null));
        when(bookingRepository.saveAndFlush(any(Booking.class))).thenAnswer(inv -> inv.getArgument(0));

        var response = bookingService.create("u1", 5L);

        assertThat(response.status()).isEqualTo(BookingStatus.PENDING);
        assertThat(response.amountMinor()).isEqualTo(100L);
        verify(bookingRepository).expireStaleForSeat(5L, NOW);
    }

    @Test
    void seatIsReleasedWhenSavingBookingFails() {
        when(seatClient.hold(eq(5L), any(), any())).thenAnswer(inv ->
                new SeatHold(5L, 1L, 100L, "UZS", inv.getArgument(1), inv.getArgument(2)));
        when(transactionTemplate.execute(any())).thenThrow(new IllegalStateException("db down"));

        assertThatThrownBy(() -> bookingService.create("u1", 5L)).isInstanceOf(IllegalStateException.class);
        verify(seatClient).releaseQuietly(eq(5L), any());
    }

    @Test
    void holdTimeoutReleasesPossibleHold() {
        when(seatClient.hold(eq(5L), any(), any()))
                .thenThrow(new ServiceUnavailableException("SEAT_SERVICE_UNAVAILABLE", "timeout"));

        assertThatThrownBy(() -> bookingService.create("u1", 5L)).isInstanceOf(ServiceUnavailableException.class);
        verify(seatClient).releaseQuietly(eq(5L), any());
    }

    private static Booking pendingBooking() {
        Booking booking = new Booking();
        booking.setUserId("u1");
        booking.setEventId(1L);
        booking.setSeatId(5L);
        booking.setAmountMinor(100L);
        booking.setCurrency("UZS");
        booking.setStatus(BookingStatus.PENDING);
        booking.setHoldToken(UUID.randomUUID());
        booking.setExpiresAt(NOW.plusSeconds(600));
        return booking;
    }
}
