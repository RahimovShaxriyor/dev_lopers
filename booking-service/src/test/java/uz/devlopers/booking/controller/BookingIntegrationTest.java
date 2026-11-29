package uz.devlopers.booking.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static uz.devlopers.common.security.TestJwts.service;
import static uz.devlopers.common.security.TestJwts.user;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import uz.devlopers.booking.TestcontainersConfiguration;
import uz.devlopers.booking.client.EventClient;
import uz.devlopers.booking.client.EventInfo;
import uz.devlopers.booking.client.PaymentClient;
import uz.devlopers.booking.client.PaymentInfo;
import uz.devlopers.booking.client.SeatClient;
import uz.devlopers.booking.client.SeatHold;
import uz.devlopers.booking.client.TicketClient;
import uz.devlopers.booking.client.TicketInfo;
import uz.devlopers.booking.service.BookingExpiryJob;
import uz.devlopers.booking.service.BookingRefundJob;
import uz.devlopers.booking.service.EventCancellationJob;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.ServiceUnavailableException;

/**
 * Real PostgreSQL; seat-, ticket-, event- and payment-service are replaced with Mockito mocks. Refund back-off is in
 * milliseconds here so the refund job can run at once.
 */
@SpringBootTest(properties = {"booking.scheduling.enabled=false", "booking.expiry.grace=PT0S",
        "booking.refund.base-delay=PT0.001S", "booking.refund.max-delay=PT0.004S",
        "booking.refund.first-check-after=PT0.001S",
        "security.service-client.client-secret=test-service-secret-0123456789abcdef"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class BookingIntegrationTest {

    private static final String USER = "user-42";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private BookingExpiryJob expiryJob;

    @MockitoBean
    private SeatClient seatClient;

    @MockitoBean
    private TicketClient ticketClient;

    @MockitoBean
    private EventClient eventClient;

    @MockitoBean
    private PaymentClient paymentClient;

    @Autowired
    private BookingRefundJob refundJob;

    @Autowired
    private EventCancellationJob cancellationJob;

    private long seatId;
    private long eventId;
    private final UUID ticketId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        seatId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        // every test books its own event: the limit of unpaid bookings is per user and event
        eventId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        holdUntil(Instant.now().plus(10, ChronoUnit.MINUTES));
        when(ticketClient.issue(any())).thenReturn(new TicketInfo(ticketId));
        when(eventClient.getEvent(anyLong())).thenAnswer(inv ->
                new EventInfo(inv.getArgument(0), "PUBLISHED", Instant.now().plus(10, ChronoUnit.DAYS)));
        when(eventClient.cancelledSince(any())).thenReturn(List.of());
        when(paymentClient.refund(anyLong(), anyLong(), any())).thenAnswer(inv ->
                new PaymentInfo(inv.getArgument(0), "REFUNDED"));
    }

    @Test
    void fullHappyPath() throws Exception {
        long bookingId = createBooking(USER);

        mockMvc.perform(get("/api/bookings/{id}", bookingId).with(user(USER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.amountMinor").value(15_000_000))
                .andExpect(jsonPath("$.holdToken").doesNotExist());

        confirm(bookingId, 501)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.paymentId").value(501))
                .andExpect(jsonPath("$.ticketId").value(ticketId.toString()));
        verify(seatClient).sell(eq(seatId), any(UUID.class));

        // retry with the same payment is safe
        confirm(bookingId, 501).andExpect(status().isOk());
        // a different payment is rejected
        confirm(bookingId, 999)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_ALREADY_CONFIRMED"));
        // a paid booking cannot be cancelled
        cancel(bookingId, USER)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_CANCELLABLE"));
    }

    @Test
    void cancelReleasesSeatAndIsIdempotent() throws Exception {
        long bookingId = createBooking(USER);

        cancel(bookingId, USER).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        cancel(bookingId, USER).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        verify(seatClient).releaseQuietly(eq(seatId), any(UUID.class));

        confirm(bookingId, 1)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_PENDING"));
    }

    @Test
    void otherUserCannotSeeOrCancelBooking() throws Exception {
        long bookingId = createBooking(USER);
        mockMvc.perform(get("/api/bookings/{id}", bookingId).with(user("intruder")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));
        cancel(bookingId, "intruder").andExpect(status().isNotFound());
    }

    @Test
    void openApiDescribesOnlyThePublicApi() throws Exception {
        String docs = mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/bookings']").exists())
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.servers[0].url").value("/"))
                .andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(docs)
                .doesNotContain("/internal/")
                .doesNotContain("CurrentUser");
    }

    @Test
    void requestWithoutTokenReturns401() throws Exception {
        mockMvc.perform(post("/api/bookings").contentType(MediaType.APPLICATION_JSON).content("{\"seatId\":1}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void userIdHeaderFromClientIsIgnored() throws Exception {
        long bookingId = createBooking(USER);
        // an attacker sends the victim's id in X-User-Id: the id from the token is used
        mockMvc.perform(get("/api/bookings/{id}", bookingId).with(user("intruder")).header("X-User-Id", USER))
                .andExpect(status().isNotFound());
    }

    @Test
    void internalApiNeedsServiceToken() throws Exception {
        long bookingId = createBooking(USER);
        mockMvc.perform(get("/internal/bookings/{id}", bookingId).with(user(USER)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mockMvc.perform(get("/internal/bookings/{id}", bookingId))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/internal/bookings/{id}", bookingId).with(service("payment-service")))
                .andExpect(status().isOk());
    }

    @Test
    void internalApiIsOnlyForPaymentService() throws Exception {
        long bookingId = createBooking(USER);
        // a valid service token of another service is not enough
        mockMvc.perform(get("/internal/bookings/{id}", bookingId).with(service("seat-service")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mockMvc.perform(post("/internal/bookings/{id}/confirm", bookingId).with(service("ticket-service"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"paymentId\":1}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/internal/bookings/{id}/start-payment", bookingId).with(service("booking-service"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"paymentId\":1}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void paymentSlowerThanTheHoldStillConfirmsThanksToStartPayment() throws Exception {
        Instant originalDeadline = Instant.now().plusSeconds(2);
        holdUntil(originalDeadline);
        long bookingId = createBooking(USER);

        String body = startPayment(bookingId, 77)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentId").value(77))
                .andReturn().getResponse().getContentAsString();
        Instant extended = Instant.parse(JsonPath.read(body, "$.expiresAt"));
        org.assertj.core.api.Assertions.assertThat(extended).isAfter(originalDeadline.plus(10, ChronoUnit.MINUTES));
        verify(seatClient).extendHold(eq(seatId), any(UUID.class), eq(extended));

        // the payment (3-D Secure ...) takes longer than the original hold and its grace (PT0S here)
        Thread.sleep(2_500);
        expiryJob.expireOverdueBookings();
        startPayment(bookingId, 77).andExpect(status().isOk()); // a retry of the same start is harmless

        confirm(bookingId, 77)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    @Test
    void startPaymentUsesBookingServiceClockAndRefusesAnExpiredBooking() throws Exception {
        holdUntil(Instant.now().minusSeconds(1));
        long bookingId = createBooking(USER);

        startPayment(bookingId, 5)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_EXPIRED"));
        verify(seatClient, never()).extendHold(anyLong(), any(), any());
    }

    @Test
    void secondPaymentCannotStartWhileOneIsInProgressAndReleaseFreesTheBooking() throws Exception {
        long bookingId = createBooking(USER);
        startPayment(bookingId, 5).andExpect(status().isOk());

        startPayment(bookingId, 6)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_PAYMENT_MISMATCH"));
        cancel(bookingId, USER).andExpect(status().isConflict()); // payment in progress

        releasePayment(bookingId, 6).andExpect(status().isNoContent()); // not bound to 6: nothing happens
        startPayment(bookingId, 6).andExpect(status().isConflict());

        releasePayment(bookingId, 5).andExpect(status().isNoContent());
        releasePayment(bookingId, 5).andExpect(status().isNoContent()); // idempotent
        mockMvc.perform(get("/api/bookings/{id}", bookingId).with(user(USER)))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.paymentId").doesNotExist());
        startPayment(bookingId, 6).andExpect(status().isOk()).andExpect(jsonPath("$.paymentId").value(6));
    }

    @Test
    void lostSeatHoldAtStartExpiresBookingWithoutCharge() throws Exception {
        long bookingId = createBooking(USER);
        doThrow(new ConflictException("SEAT_HOLD_MISMATCH", "lost"))
                .when(seatClient).extendHold(anyLong(), any(), any());

        startPayment(bookingId, 9)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_EXPIRED"));
        mockMvc.perform(get("/api/bookings/{id}", bookingId).with(user(USER)))
                .andExpect(jsonPath("$.status").value("EXPIRED"));
    }

    @Test
    void ownerRefundsAPaidBookingBeforeTheEventAndItIsIdempotent() throws Exception {
        long bookingId = paidBooking(USER, 601);

        refund(bookingId, USER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.refundReason").value("USER_REQUEST"));
        verify(ticketClient).cancel(any());
        verify(paymentClient).refund(601L, bookingId, "USER_REQUEST");
        verify(seatClient).returnSold(eq(seatId), any(UUID.class));

        refund(bookingId, USER).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REFUNDED"));
        verify(paymentClient, times(1)).refund(anyLong(), anyLong(), any());
        // a refunded booking can no longer be confirmed by a late retry of its payment
        confirm(bookingId, 601).andExpect(status().isConflict());
    }

    @Test
    void refundIsRefusedAfterTheStartForOthersAndForUnpaidBookings() throws Exception {
        long bookingId = paidBooking(USER, 602);
        refund(bookingId, "intruder")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));

        when(eventClient.getEvent(eventId)).thenReturn(new EventInfo(eventId, "PUBLISHED", Instant.now().minusSeconds(60)));
        refund(bookingId, USER)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVENT_ALREADY_STARTED"));
        bookingOf(bookingId).andExpect(jsonPath("$.status").value("CONFIRMED"));
        verify(paymentClient, never()).refund(anyLong(), anyLong(), any());

        seatId = seatId + 1;
        holdUntil(Instant.now().plus(10, ChronoUnit.MINUTES));
        long unpaid = createBooking(USER);
        refund(unpaid, USER)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_REFUNDABLE"));
    }

    @Test
    void refundWithTicketServiceDownIsRetriedByTheJobUntilItCompletes() throws Exception {
        long bookingId = paidBooking(USER, 603);
        doThrow(new ServiceUnavailableException("TICKET_SERVICE_UNAVAILABLE", "down"))
                .doNothing()
                .when(ticketClient).cancel(any());

        refund(bookingId, USER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDING"));
        verify(paymentClient, never()).refund(anyLong(), anyLong(), any()); // nothing after the failed step

        Thread.sleep(10); // past the (millisecond) back-off
        refundJob.finishDueRefunds();

        bookingOf(bookingId).andExpect(jsonPath("$.status").value("REFUNDED"));
        verify(ticketClient, times(2)).cancel(any());
        verify(paymentClient).refund(603L, bookingId, "USER_REQUEST");
        verify(seatClient).returnSold(eq(seatId), any(UUID.class));
    }

    @Test
    void ticketAlreadyUsedStopsTheRefundTheUserAskedFor() throws Exception {
        long bookingId = paidBooking(USER, 604);
        doThrow(new ConflictException("TICKET_ALREADY_USED", "used")).when(ticketClient).cancel(any());

        refund(bookingId, USER)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TICKET_ALREADY_USED"));
        bookingOf(bookingId)
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.refundReason").doesNotExist());
        verify(paymentClient, never()).refund(anyLong(), anyLong(), any());
    }

    @Test
    void cancelledEventClosesItsBookingsAndRefundsThePaidOnes() throws Exception {
        anySeatCanBeHeld();
        long paid = createBookingOfSeat(USER, 9_001);
        confirm(paid, 701).andExpect(status().isOk());
        long unpaid = createBookingOfSeat(USER, 9_002);
        long paying = createBookingOfSeat("user-2", 9_003);
        startPayment(paying, 702).andExpect(status().isOk());
        // even a ticket already used is refunded when the event is cancelled
        doThrow(new ConflictException("TICKET_ALREADY_USED", "used")).when(ticketClient).cancel(any());

        when(eventClient.cancelledSince(any())).thenReturn(List.of(eventId));
        cancellationJob.closeBookingsOfCancelledEvents();

        bookingOf(paid)
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.refundReason").value("EVENT_CANCELLED"));
        verify(paymentClient).refund(701L, paid, "EVENT_CANCELLED");
        verify(seatClient).returnSold(eq(9_001L), any(UUID.class));
        bookingOf(unpaid).andExpect(jsonPath("$.status").value("CANCELLED"));
        verify(seatClient).releaseQuietly(eq(9_002L), any(UUID.class));
        // the payment in progress decides: the seat can no longer be sold, so the booking is cancelled and the 409
        // makes payment-service refund the charge
        mockMvc.perform(get("/api/bookings/{id}", paying).with(user("user-2"))).andExpect(jsonPath("$.status").value("PENDING"));
        doThrow(new ConflictException("EVENT_NOT_BOOKABLE", "cancelled")).when(seatClient).sell(eq(9_003L), any());
        confirm(paying, 702)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVENT_NOT_BOOKABLE"));
        mockMvc.perform(get("/api/bookings/{id}", paying).with(user("user-2"))).andExpect(jsonPath("$.status").value("CANCELLED"));
        verify(seatClient).releaseQuietly(eq(9_003L), any(UUID.class));

        // a second run finds nothing left to do
        cancellationJob.closeBookingsOfCancelledEvents();
        verify(paymentClient, times(1)).refund(anyLong(), anyLong(), any());
    }

    @Test
    void cancelledEventStopsAPaymentBeforeTheCharge() throws Exception {
        long bookingId = createBooking(USER);
        doThrow(new ConflictException("EVENT_NOT_BOOKABLE", "cancelled"))
                .when(seatClient).extendHold(anyLong(), any(), any());

        startPayment(bookingId, 9)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVENT_NOT_BOOKABLE"));
        bookingOf(bookingId).andExpect(jsonPath("$.status").value("CANCELLED"));
        verify(seatClient).releaseQuietly(eq(seatId), any(UUID.class));
    }

    @Test
    void eleventhUnpaidSeatOfTheSameEventIsRefused() throws Exception {
        anySeatCanBeHeld();
        List<Long> bookings = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            bookings.add(createBookingOfSeat(USER, 5_000 + i));
        }
        createRequestOfSeat(USER, 5_011)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_LIMIT_REACHED"));
        verify(seatClient).releaseQuietly(eq(5_011L), any(UUID.class));
        // another user is not affected, and a cancelled booking frees a place
        createRequestOfSeat("user-2", 5_012).andExpect(status().isCreated());
        cancel(bookings.getFirst(), USER).andExpect(status().isOk());
        createRequestOfSeat(USER, 5_011).andExpect(status().isCreated());
    }

    @Test
    void parallelBookingsOfOneUserNeverPassTheLimit() throws Exception {
        anySeatCanBeHeld();
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(15)) {
            for (int i = 0; i < 15; i++) {
                long seat = 6_000 + i;
                results.add(pool.submit(() -> {
                    start.await();
                    return createRequestOfSeat(USER, seat).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            int created = 0;
            int refused = 0;
            for (Future<Integer> result : results) {
                int status = result.get();
                if (status == 201) {
                    created++;
                } else if (status == 409) {
                    refused++;
                }
            }
            org.assertj.core.api.Assertions.assertThat(created).isEqualTo(10);
            org.assertj.core.api.Assertions.assertThat(refused).isEqualTo(5);
        }
    }

    @Test
    void ownBookingsAreListedNewestFirstWithPaging() throws Exception {
        anySeatCanBeHeld();
        String owner = "lister-" + UUID.randomUUID();
        long older = createBookingOfSeat(owner, 7_001);
        long newer = createBookingOfSeat(owner, 7_002);
        createBookingOfSeat("someone-else", 7_003);

        mockMvc.perform(get("/api/bookings").param("size", "1").with(user(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items[0].id").value(newer));
        mockMvc.perform(get("/api/bookings").param("page", "1").param("size", "1").with(user(owner)))
                .andExpect(jsonPath("$.items[0].id").value(older))
                .andExpect(jsonPath("$.items[0].holdToken").doesNotExist());
        mockMvc.perform(get("/api/bookings").param("size", "101").with(user(owner)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/bookings")).andExpect(status().isUnauthorized());
    }

    @Test
    void bodyValidationErrorsAreKeyedByField() throws Exception {
        mockMvc.perform(post("/api/bookings").with(user(USER))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.seatId").exists());
    }

    @Test
    void seatTakenReturns409WithSeatServiceCode() throws Exception {
        when(seatClient.hold(eq(seatId), any(), any()))
                .thenThrow(new ConflictException("SEAT_NOT_AVAILABLE", "Seat is not available"));

        createRequest(USER)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEAT_NOT_AVAILABLE"));
    }

    @Test
    void databaseRejectsSecondActiveBookingForSameSeat() throws Exception {
        createBooking(USER);
        // even if seat-service wrongly allowed a second hold, the DB unique index stops it
        createRequest("user-2")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEAT_ALREADY_BOOKED"));
    }

    @Test
    void overdueBookingIsExpiredByJobAndCannotBePaid() throws Exception {
        holdUntil(Instant.now().minus(1, ChronoUnit.SECONDS));
        long bookingId = createBooking(USER);

        expiryJob.expireOverdueBookings();

        mockMvc.perform(get("/api/bookings/{id}", bookingId).with(user(USER)))
                .andExpect(jsonPath("$.status").value("EXPIRED"));
        verify(seatClient).releaseQuietly(eq(seatId), any(UUID.class));
        confirm(bookingId, 7)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_EXPIRED"));
    }

    @Test
    void lostSeatDuringPaymentExpiresBooking() throws Exception {
        long bookingId = createBooking(USER);
        doThrow(new ConflictException("SEAT_HOLD_MISMATCH", "lost"))
                .when(seatClient).sell(anyLong(), any());

        confirm(bookingId, 8)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_EXPIRED"));
        mockMvc.perform(get("/api/bookings/{id}", bookingId).with(user(USER)))
                .andExpect(jsonPath("$.status").value("EXPIRED"));
    }

    private void holdUntil(Instant until) {
        when(seatClient.hold(eq(seatId), any(UUID.class), any(Instant.class))).thenAnswer(inv ->
                new SeatHold(seatId, eventId, 15_000_000L, "UZS", inv.getArgument(1), until));
    }

    /** Any seat of this test's event can be held (for tests that book several seats). */
    private void anySeatCanBeHeld() {
        when(seatClient.hold(anyLong(), any(UUID.class), any(Instant.class))).thenAnswer(inv ->
                new SeatHold(inv.getArgument(0), eventId, 100L, "UZS", inv.getArgument(1),
                        Instant.now().plus(10, ChronoUnit.MINUTES)));
    }

    private long paidBooking(String user, long paymentId) throws Exception {
        long bookingId = createBooking(user);
        confirm(bookingId, paymentId).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));
        return bookingId;
    }

    private ResultActions refund(long bookingId, String user) throws Exception {
        return mockMvc.perform(post("/api/bookings/{id}/refund", bookingId).with(user(user)));
    }

    private ResultActions bookingOf(long bookingId) throws Exception {
        return mockMvc.perform(get("/api/bookings/{id}", bookingId).with(user(USER)));
    }

    private long createBooking(String user) throws Exception {
        String body = createRequest(user)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private long createBookingOfSeat(String user, long seat) throws Exception {
        String body = createRequestOfSeat(user, seat)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private ResultActions createRequestOfSeat(String user, long seat) throws Exception {
        return mockMvc.perform(post("/api/bookings").with(user(user))
                .contentType(MediaType.APPLICATION_JSON).content("{\"seatId\":" + seat + "}"));
    }

    private ResultActions createRequest(String user) throws Exception {
        return mockMvc.perform(post("/api/bookings").with(user(user))
                .contentType(MediaType.APPLICATION_JSON).content("{\"seatId\":" + seatId + "}"));
    }

    private ResultActions confirm(long bookingId, long paymentId) throws Exception {
        return mockMvc.perform(post("/internal/bookings/{id}/confirm", bookingId).with(service("payment-service"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"paymentId\":" + paymentId + "}"));
    }

    private ResultActions startPayment(long bookingId, long paymentId) throws Exception {
        return mockMvc.perform(post("/internal/bookings/{id}/start-payment", bookingId).with(service("payment-service"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"paymentId\":" + paymentId + "}"));
    }

    private ResultActions releasePayment(long bookingId, long paymentId) throws Exception {
        return mockMvc.perform(post("/internal/bookings/{id}/release-payment", bookingId).with(service("payment-service"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"paymentId\":" + paymentId + "}"));
    }

    private ResultActions cancel(long bookingId, String user) throws Exception {
        return mockMvc.perform(post("/api/bookings/{id}/cancel", bookingId).with(user(user)));
    }
}
