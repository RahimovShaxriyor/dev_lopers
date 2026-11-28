package uz.devlopers.booking.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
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
import java.util.UUID;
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
import uz.devlopers.booking.client.SeatClient;
import uz.devlopers.booking.client.SeatHold;
import uz.devlopers.booking.client.TicketClient;
import uz.devlopers.booking.client.TicketInfo;
import uz.devlopers.booking.service.BookingExpiryJob;
import uz.devlopers.common.exception.ConflictException;

/** Real PostgreSQL; seat-service and ticket-service are replaced with Mockito mocks. */
@SpringBootTest(properties = {"booking.scheduling.enabled=false", "booking.expiry.grace=PT0S",
        "security.service-client.client-secret=test-secret"})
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

    private long seatId;
    private final UUID ticketId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        seatId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        holdUntil(Instant.now().plus(10, ChronoUnit.MINUTES));
        when(ticketClient.issue(any())).thenReturn(new TicketInfo(ticketId));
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
                new SeatHold(seatId, 3L, 15_000_000L, "UZS", inv.getArgument(1), until));
    }

    private long createBooking(String user) throws Exception {
        String body = createRequest(user)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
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
