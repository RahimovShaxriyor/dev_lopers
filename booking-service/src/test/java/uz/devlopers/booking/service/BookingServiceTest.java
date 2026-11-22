package uz.devlopers.booking.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import uz.devlopers.booking.client.SeatClient;
import uz.devlopers.booking.client.SeatHold;
import uz.devlopers.booking.client.TicketClient;
import uz.devlopers.booking.client.TicketInfo;
import uz.devlopers.booking.entity.Booking;
import uz.devlopers.booking.entity.BookingStatus;
import uz.devlopers.booking.exception.ConflictException;
import uz.devlopers.booking.exception.ServiceUnavailableException;
import uz.devlopers.booking.mapper.BookingMapper;
import uz.devlopers.booking.repository.BookingRepository;

@ExtendWith(MockitoExtension.class)
class BookingServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-22T10:00:00Z");

    @Mock
    private BookingRepository bookingRepository;
    @Mock
    private SeatClient seatClient;
    @Mock
    private TicketClient ticketClient;
    @Mock
    private TransactionTemplate transactionTemplate;

    private BookingService bookingService;

    @BeforeEach
    void setUp() {
        bookingService = new BookingService(bookingRepository, new BookingMapper(), seatClient, ticketClient,
                transactionTemplate, Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofMinutes(10), Duration.ofSeconds(30));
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
    void confirmSellsSeatBeforeIssuingTicket() {
        Booking booking = pendingBooking();
        when(bookingRepository.findById(1L)).thenReturn(Optional.of(booking));
        when(bookingRepository.attachPayment(1L, 9L, NOW.minusSeconds(30), NOW)).thenReturn(1);
        UUID ticketId = UUID.randomUUID();
        when(ticketClient.issue(booking)).thenReturn(new TicketInfo(ticketId));

        bookingService.confirm(1L, 9L);

        InOrder order = inOrder(seatClient, ticketClient, bookingRepository);
        order.verify(seatClient).sell(5L, booking.getHoldToken());
        order.verify(ticketClient).issue(booking);
        order.verify(bookingRepository).markConfirmed(1L, 9L, ticketId, NOW);
    }

    @Test
    void ticketServiceDownLeavesBookingPendingForRetry() {
        Booking booking = pendingBooking();
        when(bookingRepository.findById(1L)).thenReturn(Optional.of(booking));
        when(bookingRepository.attachPayment(1L, 9L, NOW.minusSeconds(30), NOW)).thenReturn(1);
        when(ticketClient.issue(booking)).thenThrow(new ServiceUnavailableException("TICKET_SERVICE_UNAVAILABLE", "x"));

        assertThatThrownBy(() -> bookingService.confirm(1L, 9L)).isInstanceOf(ServiceUnavailableException.class);
        verify(bookingRepository, never()).markConfirmed(any(), any(), any(), any());
    }

    @Test
    void parallelRetryWithSamePaymentIsNotAnError() {
        Booking pending = pendingBooking();
        Booking confirmedMeanwhile = pendingBooking();
        confirmedMeanwhile.setStatus(BookingStatus.CONFIRMED);
        ReflectionTestUtils.setField(confirmedMeanwhile, "paymentId", 9L);
        ReflectionTestUtils.setField(confirmedMeanwhile, "ticketId", UUID.randomUUID());
        when(bookingRepository.findById(1L)).thenReturn(Optional.of(pending))
                .thenReturn(Optional.of(confirmedMeanwhile));
        when(bookingRepository.attachPayment(1L, 9L, NOW.minusSeconds(30), NOW)).thenReturn(0);

        var response = bookingService.confirm(1L, 9L);

        assertThat(response.status()).isEqualTo(BookingStatus.CONFIRMED);
        verify(seatClient, never()).sell(any(), any());
    }

    @Test
    void holdTimeoutReleasesPossibleHold() {
        when(seatClient.hold(eq(5L), any(), any()))
                .thenThrow(new ServiceUnavailableException("SEAT_SERVICE_UNAVAILABLE", "timeout"));

        assertThatThrownBy(() -> bookingService.create("u1", 5L)).isInstanceOf(ServiceUnavailableException.class);
        verify(seatClient).releaseQuietly(eq(5L), any());
    }

    @Test
    void ticketConflictAfterSellIsRetryableNotRefundable() {
        Booking booking = pendingBooking();
        when(bookingRepository.findById(1L)).thenReturn(Optional.of(booking));
        when(bookingRepository.attachPayment(1L, 9L, NOW.minusSeconds(30), NOW)).thenReturn(1);
        when(ticketClient.issue(booking)).thenThrow(new ConflictException("TICKET_BOOKING_MISMATCH", "x"));

        assertThatThrownBy(() -> bookingService.confirm(1L, 9L))
                .isInstanceOf(ServiceUnavailableException.class)
                .hasFieldOrPropertyWithValue("code", "TICKET_ISSUE_FAILED");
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
