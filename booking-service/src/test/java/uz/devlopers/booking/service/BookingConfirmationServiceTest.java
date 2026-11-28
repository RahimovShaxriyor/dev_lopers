package uz.devlopers.booking.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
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
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import uz.devlopers.booking.client.SeatClient;
import uz.devlopers.booking.client.TicketClient;
import uz.devlopers.booking.client.TicketInfo;
import uz.devlopers.booking.entity.Booking;
import uz.devlopers.booking.entity.BookingStatus;
import uz.devlopers.booking.mapper.BookingMapper;
import uz.devlopers.booking.repository.BookingRepository;
import uz.devlopers.common.exception.ApiException;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.ServiceUnavailableException;

@ExtendWith(MockitoExtension.class)
class BookingConfirmationServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-22T10:00:00Z");

    @Mock
    private BookingRepository bookingRepository;
    @Mock
    private SeatClient seatClient;
    @Mock
    private TicketClient ticketClient;

    private BookingConfirmationService bookingService;

    @BeforeEach
    void setUp() {
        bookingService = new BookingConfirmationService(bookingRepository, new BookingMapper(), seatClient,
                ticketClient, Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofSeconds(30), Duration.ofMinutes(15),
                Duration.ofMinutes(25));
    }

    @Test
    void confirmSellsSeatBeforeIssuingTicket() {
        Booking booking = pendingBooking();
        when(bookingRepository.findById(1L)).thenReturn(Optional.of(booking));
        when(bookingRepository.attachPayment(1L, 9L, NOW.minusSeconds(30), NOW)).thenReturn(1);
        UUID ticketId = UUID.randomUUID();
        when(ticketClient.issue(booking)).thenReturn(new TicketInfo(ticketId));
        when(bookingRepository.markConfirmed(1L, 9L, ticketId, NOW)).thenReturn(1);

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
    void ticketRefusedAfterSellIsPermanentButNeverARefund() {
        Booking booking = pendingBooking();
        when(bookingRepository.findById(1L)).thenReturn(Optional.of(booking));
        when(bookingRepository.attachPayment(1L, 9L, NOW.minusSeconds(30), NOW)).thenReturn(1);
        when(ticketClient.issue(booking)).thenThrow(new ConflictException("TICKET_BOOKING_MISMATCH", "x"));

        // 422, not 409/404 (those make payment-service refund) and not 503 (retried forever)
        assertThatThrownBy(() -> bookingService.confirm(1L, 9L))
                .isInstanceOf(ApiException.class)
                .isNotInstanceOf(ConflictException.class)
                .hasFieldOrPropertyWithValue("status", HttpStatus.UNPROCESSABLE_CONTENT)
                .hasFieldOrPropertyWithValue("code", "TICKET_ISSUE_REJECTED");
    }

    @Test
    void bookingChangedWhileConfirmingIsRetryableNotSilentlyIgnored() {
        Booking booking = pendingBooking();
        Booking releasedMeanwhile = pendingBooking(); // e.g. unbound: markConfirmed finds no matching row
        when(bookingRepository.findById(1L)).thenReturn(Optional.of(booking)).thenReturn(Optional.of(releasedMeanwhile));
        when(bookingRepository.attachPayment(1L, 9L, NOW.minusSeconds(30), NOW)).thenReturn(1);
        UUID ticketId = UUID.randomUUID();
        when(ticketClient.issue(booking)).thenReturn(new TicketInfo(ticketId));
        when(bookingRepository.markConfirmed(1L, 9L, ticketId, NOW)).thenReturn(0);

        assertThatThrownBy(() -> bookingService.confirm(1L, 9L))
                .isInstanceOf(ServiceUnavailableException.class)
                .hasFieldOrPropertyWithValue("code", "BOOKING_CONFIRMATION_CONFLICT");
    }

    @Test
    void parallelConfirmThatFinishedFirstIsNotAnError() {
        Booking booking = pendingBooking();
        Booking confirmed = pendingBooking();
        confirmed.setStatus(BookingStatus.CONFIRMED);
        ReflectionTestUtils.setField(confirmed, "paymentId", 9L);
        ReflectionTestUtils.setField(confirmed, "ticketId", UUID.randomUUID());
        when(bookingRepository.findById(1L)).thenReturn(Optional.of(booking)).thenReturn(Optional.of(confirmed));
        when(bookingRepository.attachPayment(1L, 9L, NOW.minusSeconds(30), NOW)).thenReturn(1);
        UUID ticketId = UUID.randomUUID();
        when(ticketClient.issue(booking)).thenReturn(new TicketInfo(ticketId));
        when(bookingRepository.markConfirmed(1L, 9L, ticketId, NOW)).thenReturn(0);

        assertThat(bookingService.confirm(1L, 9L).status()).isEqualTo(BookingStatus.CONFIRMED);
    }

    @Test
    void startPaymentExtendsTheSeatHoldBeforeBindingThePayment() {
        Booking booking = pendingBooking();
        booking.setCreatedAt(NOW.minusSeconds(60));
        booking.setExpiresAt(NOW.plusSeconds(30)); // the visitor pays 30 s before the deadline
        when(bookingRepository.findById(1L)).thenReturn(Optional.of(booking));
        Instant payUntil = NOW.plus(Duration.ofMinutes(15));
        when(bookingRepository.startPayment(1L, 9L, payUntil, NOW)).thenReturn(1);

        bookingService.startPayment(1L, 9L);

        InOrder order = inOrder(seatClient, bookingRepository);
        order.verify(seatClient).extendHold(5L, booking.getHoldToken(), payUntil);
        order.verify(bookingRepository).startPayment(1L, 9L, payUntil, NOW);
    }

    @Test
    void startPaymentNeverExtendsBeyondTheMaximumHold() {
        Booking booking = pendingBooking();
        booking.setCreatedAt(NOW.minus(Duration.ofMinutes(20))); // repeated attempts must not keep the seat forever
        booking.setExpiresAt(NOW.plusSeconds(60));
        when(bookingRepository.findById(1L)).thenReturn(Optional.of(booking));
        Instant limit = booking.getCreatedAt().plus(Duration.ofMinutes(25));
        when(bookingRepository.startPayment(1L, 9L, limit, NOW)).thenReturn(1);

        bookingService.startPayment(1L, 9L);

        verify(seatClient).extendHold(5L, booking.getHoldToken(), limit);
    }

    @Test
    void startPaymentIsRefusedByOurClockAfterTheDeadline() {
        Booking booking = pendingBooking();
        booking.setExpiresAt(NOW.minusSeconds(1));
        when(bookingRepository.findById(1L)).thenReturn(Optional.of(booking));

        assertThatThrownBy(() -> bookingService.startPayment(1L, 9L))
                .isInstanceOf(ConflictException.class)
                .hasFieldOrPropertyWithValue("code", "BOOKING_EXPIRED");
        verify(seatClient, never()).extendHold(any(), any(), any());
    }

    @Test
    void lostSeatHoldExpiresTheBookingBeforeAnyCharge() {
        Booking booking = pendingBooking();
        booking.setCreatedAt(NOW.minusSeconds(60));
        when(bookingRepository.findById(1L)).thenReturn(Optional.of(booking));
        doThrow(new ConflictException("SEAT_HOLD_MISMATCH", "lost")).when(seatClient).extendHold(any(), any(), any());

        assertThatThrownBy(() -> bookingService.startPayment(1L, 9L))
                .hasFieldOrPropertyWithValue("code", "BOOKING_EXPIRED");
        verify(bookingRepository).expireAfterLostHold(1L, NOW);
        verify(bookingRepository, never()).startPayment(any(), any(), any(), any());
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
        booking.setCreatedAt(NOW.minusSeconds(10));
        ReflectionTestUtils.setField(booking, "id", 1L); // loaded entities always have an id
        return booking;
    }
}
