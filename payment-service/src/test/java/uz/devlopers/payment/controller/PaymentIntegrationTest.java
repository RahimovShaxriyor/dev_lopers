package uz.devlopers.payment.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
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
import io.micrometer.core.instrument.Metrics;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import uz.devlopers.common.exception.ApiException;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.ServiceUnavailableException;
import uz.devlopers.payment.TestcontainersConfiguration;
import uz.devlopers.payment.client.BookingClient;
import uz.devlopers.payment.client.BookingInfo;
import uz.devlopers.payment.dto.CreatePaymentRequest;
import uz.devlopers.payment.entity.Payment;
import uz.devlopers.payment.entity.PaymentStatus;
import uz.devlopers.payment.repository.PaymentRepository;
import uz.devlopers.payment.service.MockPaymentProvider;
import uz.devlopers.payment.service.PaymentConfirmationService;
import uz.devlopers.payment.service.PaymentProvider;
import uz.devlopers.payment.service.PaymentRecoveryJob;
import uz.devlopers.payment.service.PaymentService;

/**
 * Real PostgreSQL; booking-service is a Mockito mock; the mock provider is spied to count charges and to simulate
 * lost answers. Back-off is in milliseconds here (1, 2, 4, 4 ms; 4 attempts) so the recovery job can run at once.
 */
@SpringBootTest(properties = {"payment.scheduling.enabled=false",
        "payment.recovery.base-delay=PT0.001S", "payment.recovery.max-delay=PT0.004S",
        "payment.recovery.max-attempts=4", "payment.recovery.pending-check-after=PT0S",
        "security.service-client.client-secret=test-service-secret-0123456789abcdef"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PaymentIntegrationTest {

    private static final String USER = "user-7";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private PaymentConfirmationService paymentConfirmationService;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private PaymentRecoveryJob recoveryJob;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private BookingClient bookingClient;

    @MockitoSpyBean
    private MockPaymentProvider paymentProvider;

    private long bookingId;

    @BeforeEach
    void setUp() {
        bookingId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        when(bookingClient.getBooking(bookingId)).thenReturn(new BookingInfo(bookingId, USER, 15_000_000L, "UZS",
                "PENDING"));
    }

    @Test
    void successfulPaymentConfirmsBookingAndReplayReturnsSamePayment() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = pay(key, USER, bookingId, "tok_success")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.amountMinor").value(15_000_000))
                .andExpect(jsonPath("$.bookingConfirmed").value(true))
                .andExpect(jsonPath("$.needsAttention").value(false))
                .andReturn().getResponse().getContentAsString();
        long paymentId = ((Number) JsonPath.read(body, "$.id")).longValue();
        // the booking is bound (and its hold extended) BEFORE the money is charged
        InOrder order = inOrder(bookingClient, paymentProvider);
        order.verify(bookingClient).startPayment(bookingId, paymentId);
        order.verify(paymentProvider).charge(15_000_000L, "UZS", "tok_success", PaymentProvider.chargeKey(paymentId));
        order.verify(bookingClient).confirmBooking(bookingId, paymentId);

        pay(key, USER, bookingId, "tok_success")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(paymentId));
        verify(paymentProvider, times(1)).charge(anyLong(), anyString(), anyString(), anyString());

        mockMvc.perform(get("/api/payments/{id}", paymentId).with(user(USER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"));
        mockMvc.perform(get("/api/payments/{id}", paymentId).with(user("someone-else")))
                .andExpect(status().isNotFound());
        assertThat(payment(paymentId).getNextRetryAt()).isNull(); // nothing left for the recovery job
    }

    @Test
    void sameKeyForDifferentBookingIsRejected() throws Exception {
        String key = UUID.randomUUID().toString();
        pay(key, USER, bookingId, "tok_success").andExpect(status().isCreated());
        pay(key, USER, bookingId + 1, "tok_success")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    void sameKeyFromTwoUsersCreatesTwoPayments() throws Exception {
        String key = "shared-key-" + UUID.randomUUID();
        long otherBooking = bookingId == Long.MAX_VALUE ? bookingId - 1 : bookingId + 1;
        when(bookingClient.getBooking(otherBooking)).thenReturn(new BookingInfo(otherBooking, "user-8", 100L, "UZS",
                "PENDING"));

        String first = pay(key, USER, bookingId, "tok_success").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String second = pay(key, "user-8", otherBooking, "tok_success").andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andReturn().getResponse().getContentAsString();

        assertThat((Object) JsonPath.read(second, "$.id")).isNotEqualTo(JsonPath.read(first, "$.id"));
    }

    @Test
    void declinedPaymentReleasesTheBookingAndCanBeRetriedWithNewKey() throws Exception {
        String body = pay(UUID.randomUUID().toString(), USER, bookingId, MockPaymentProvider.DECLINED_TOKEN)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.failureReason").value("CARD_DECLINED"))
                .andReturn().getResponse().getContentAsString();
        long failedId = ((Number) JsonPath.read(body, "$.id")).longValue();
        verify(bookingClient).releasePayment(bookingId, failedId);
        assertThat(payment(failedId).getNextRetryAt()).isNull();

        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCESS"));
    }

    @Test
    void failedReleaseOfTheBookingIsRetriedInTheBackground() throws Exception {
        doThrow(new ServiceUnavailableException("BOOKING_SERVICE_UNAVAILABLE", "down"))
                .doNothing()
                .when(bookingClient).releasePayment(eq(bookingId), anyLong());
        pay(UUID.randomUUID().toString(), USER, bookingId, MockPaymentProvider.DECLINED_TOKEN)
                .andExpect(jsonPath("$.status").value("FAILED"));
        long paymentId = paymentIdForBooking();
        assertThat(payment(paymentId).getNextRetryAt()).isNotNull();

        runRecoveryJob();

        verify(bookingClient, times(2)).releasePayment(bookingId, paymentId);
        assertThat(payment(paymentId).getNextRetryAt()).isNull();
    }

    @Test
    void secondSuccessfulPaymentForSameBookingIsRejected() throws Exception {
        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success").andExpect(status().isCreated());
        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYMENT_ALREADY_EXISTS"));
    }

    @Test
    void bookingRefusingToStartThePaymentMeansNoCharge() throws Exception {
        // booking-service decides by its own clock: the deadline is over
        doThrow(new ConflictException("BOOKING_EXPIRED", "expired"))
                .when(bookingClient).startPayment(eq(bookingId), anyLong());

        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_EXPIRED"));
        verify(paymentProvider, never()).charge(anyLong(), anyString(), anyString(), anyString());
        Payment failed = payment(paymentIdForBooking());
        assertThat(failed.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(failed.getFailureReason()).isEqualTo("BOOKING_EXPIRED");
    }

    @Test
    void bookingServiceDownAtStartMeansNoChargeAndTheBookingIsReleased() throws Exception {
        doThrow(new ServiceUnavailableException("BOOKING_SERVICE_UNAVAILABLE", "timeout"))
                .when(bookingClient).startPayment(eq(bookingId), anyLong());

        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success")
                .andExpect(status().isServiceUnavailable());
        verify(paymentProvider, never()).charge(anyLong(), anyString(), anyString(), anyString());
        // the timed out start may have bound the payment on the other side
        verify(bookingClient).releasePayment(bookingId, paymentIdForBooking());
        assertThat(payment(paymentIdForBooking()).getStatus()).isEqualTo(PaymentStatus.FAILED);
    }

    @Test
    void lostProviderAnswerLeavesPaymentPendingAndTheJobReconcilesIt() throws Exception {
        // the provider charges, but its answer never arrives
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("read timeout");
        }).when(paymentProvider).charge(anyLong(), anyString(), anyString(), anyString());

        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"));
        verify(bookingClient, never()).confirmBooking(anyLong(), anyLong());

        runRecoveryJob();

        long paymentId = paymentIdForBooking();
        mockMvc.perform(get("/api/payments/{id}", paymentId).with(user(USER)))
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.bookingConfirmed").value(true));
        verify(bookingClient).confirmBooking(bookingId, paymentId);
        verify(paymentProvider, times(1)).charge(anyLong(), anyString(), anyString(), anyString());
    }

    @Test
    void replayOfPendingPaymentReconcilesIt() throws Exception {
        String key = UUID.randomUUID().toString();
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("connection reset");
        }).when(paymentProvider).charge(anyLong(), anyString(), anyString(), anyString());
        pay(key, USER, bookingId, "tok_success").andExpect(jsonPath("$.status").value("PENDING"));

        pay(key, USER, bookingId, "tok_success")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.bookingConfirmed").value(true));
        verify(paymentProvider, times(1)).charge(anyLong(), anyString(), anyString(), anyString());
    }

    @Test
    void chargeThatNeverReachedTheProviderFailsAfterTheGiveUpTime() throws Exception {
        doThrow(new IllegalStateException("connection refused"))
                .when(paymentProvider).charge(anyLong(), anyString(), anyString(), anyString());
        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success")
                .andExpect(jsonPath("$.status").value("PENDING"));
        long paymentId = paymentIdForBooking();

        runRecoveryJob(); // the provider does not know it yet, but it may still be on its way
        assertThat(payment(paymentId).getStatus()).isEqualTo(PaymentStatus.PENDING);

        jdbcTemplate.update("update payments set created_at = created_at - interval '11 minutes' where id = ?",
                paymentId);
        runRecoveryJob();

        Payment failed = payment(paymentId);
        assertThat(failed.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(failed.getFailureReason()).isEqualTo("PROVIDER_NO_ANSWER");
        verify(bookingClient).releasePayment(bookingId, paymentId);
        // the booking is free for a new attempt
        doCallRealMethod().when(paymentProvider).charge(anyLong(), anyString(), anyString(), anyString());
        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCESS"));
    }

    @Test
    void lateChargeOfAPaymentAlreadyGivenUpIsRefunded() throws Exception {
        doThrow(new IllegalStateException("connection refused"))
                .when(paymentProvider).charge(anyLong(), anyString(), anyString(), anyString());
        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success");
        long paymentId = paymentIdForBooking();
        jdbcTemplate.update("update payments set created_at = created_at - interval '11 minutes' where id = ?",
                paymentId);
        runRecoveryJob();
        assertThat(payment(paymentId).getStatus()).isEqualTo(PaymentStatus.FAILED);

        // ... and then the first request's charge comes back successful after all
        Payment result = paymentConfirmationService.applyChargeResult(payment(paymentId),
                PaymentProvider.ChargeResult.success("mock_late"));

        assertThat(result.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(result.getFailureReason()).isEqualTo("LATE_CHARGE");
        verify(paymentProvider).refund("mock_late", 15_000_000L, "UZS", PaymentProvider.refundKey(paymentId));
    }

    @Test
    void lateChargeWhileTheBookingReleaseIsStillDueReleasesItAndRefunds() throws Exception {
        doThrow(new IllegalStateException("connection refused"))
                .when(paymentProvider).charge(anyLong(), anyString(), anyString(), anyString());
        doThrow(new ServiceUnavailableException("BOOKING_SERVICE_UNAVAILABLE", "down"))
                .when(bookingClient).releasePayment(eq(bookingId), anyLong());
        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success");
        long paymentId = paymentIdForBooking();
        jdbcTemplate.update("update payments set created_at = created_at - interval '11 minutes' where id = ?",
                paymentId);
        runRecoveryJob(); // FAILED, the release failed and is due again later
        assertThat(payment(paymentId).getNextRetryAt()).isNotNull();

        List<PaymentStatus> statusDuringRelease = new ArrayList<>();
        doAnswer(invocation -> statusDuringRelease.add(payment(paymentId).getStatus()))
                .when(bookingClient).releasePayment(eq(bookingId), anyLong());
        Payment result = paymentConfirmationService.applyChargeResult(payment(paymentId),
                PaymentProvider.ChargeResult.success("mock_late"));
        assertThat(statusDuringRelease).containsExactly(PaymentStatus.FAILED); // released before REFUND_PENDING

        assertThat(result.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
        InOrder order = inOrder(bookingClient, paymentProvider);
        order.verify(bookingClient, times(2)).releasePayment(bookingId, paymentId); // the failed try, then this one
        order.verify(paymentProvider).refund("mock_late", 15_000_000L, "UZS", PaymentProvider.refundKey(paymentId));
    }

    @Test
    void lateChargeIsRefundedEvenIfTheBookingStillCannotBeReleased() throws Exception {
        doThrow(new IllegalStateException("connection refused"))
                .when(paymentProvider).charge(anyLong(), anyString(), anyString(), anyString());
        doThrow(new ServiceUnavailableException("BOOKING_SERVICE_UNAVAILABLE", "down"))
                .when(bookingClient).releasePayment(eq(bookingId), anyLong());
        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success");
        long paymentId = paymentIdForBooking();
        jdbcTemplate.update("update payments set created_at = created_at - interval '11 minutes' where id = ?",
                paymentId);
        runRecoveryJob();
        // not even translated by the client: the refund must still follow
        doThrow(new IllegalStateException("token request failed"))
                .when(bookingClient).releasePayment(eq(bookingId), anyLong());
        double alertsBefore = Metrics.globalRegistry.counter("payments.needs_attention").count();

        Payment result = paymentConfirmationService.applyChargeResult(payment(paymentId),
                PaymentProvider.ChargeResult.success("mock_late"));

        assertThat(result.getStatus()).isEqualTo(PaymentStatus.REFUNDED); // the money goes back first of all
        assertThat(Metrics.globalRegistry.counter("payments.needs_attention").count()).isEqualTo(alertsBefore + 1);
    }

    @Test
    void paymentIsRefundedWhenBookingCannotBeConfirmed() throws Exception {
        doThrow(new ConflictException("BOOKING_EXPIRED", "expired"))
                .when(bookingClient).confirmBooking(eq(bookingId), anyLong());

        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.failureReason").value("BOOKING_EXPIRED"));
        verify(paymentProvider).refund(anyString(), eq(15_000_000L), eq("UZS"),
                eq(PaymentProvider.refundKey(paymentIdForBooking())));
    }

    @Test
    void failedRefundStaysRefundPendingAndIsRetriedUntilRefunded() throws Exception {
        doThrow(new ConflictException("BOOKING_EXPIRED", "expired"))
                .when(bookingClient).confirmBooking(eq(bookingId), anyLong());
        doThrow(new IllegalStateException("provider down"))
                .doCallRealMethod()
                .when(paymentProvider).refund(anyString(), anyLong(), anyString(), anyString());

        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REFUND_PENDING"))
                .andExpect(jsonPath("$.failureReason").value("BOOKING_EXPIRED"));

        runRecoveryJob();

        long paymentId = paymentIdForBooking();
        mockMvc.perform(get("/api/payments/{id}", paymentId).with(user(USER)))
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.failureReason").value("BOOKING_EXPIRED"));
        // the same refund key both times: the provider never refunds twice
        verify(paymentProvider, times(2)).refund(anyString(), eq(15_000_000L), eq("UZS"),
                eq(PaymentProvider.refundKey(paymentId)));
    }

    @Test
    void bookingServiceDownThenRetryFinishesConfirmation() throws Exception {
        String key = UUID.randomUUID().toString();
        doThrow(new ServiceUnavailableException("BOOKING_SERVICE_UNAVAILABLE", "down"))
                .when(bookingClient).confirmBooking(eq(bookingId), anyLong());

        pay(key, USER, bookingId, "tok_success")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("BOOKING_CONFIRMATION_PENDING"));

        doNothing().when(bookingClient).confirmBooking(eq(bookingId), anyLong());
        pay(key, USER, bookingId, "tok_success")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.bookingConfirmed").value(true));
        verify(paymentProvider, times(1)).charge(anyLong(), anyString(), anyString(), anyString());
    }

    @Test
    void backgroundJobFinishesConfirmationWithoutClientRetry() throws Exception {
        doThrow(new ServiceUnavailableException("BOOKING_SERVICE_UNAVAILABLE", "down"))
                .when(bookingClient).confirmBooking(eq(bookingId), anyLong());
        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success")
                .andExpect(status().isServiceUnavailable());

        doNothing().when(bookingClient).confirmBooking(eq(bookingId), anyLong());
        runRecoveryJob();

        long paymentId = paymentIdForBooking();
        mockMvc.perform(get("/api/payments/{id}", paymentId).with(user(USER)))
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.bookingConfirmed").value(true));
    }

    @Test
    void unreachableBookingIsRetriedWithBackOffAndThenNeedsAttention() throws Exception {
        doThrow(new ServiceUnavailableException("BOOKING_SERVICE_UNAVAILABLE", "down"))
                .when(bookingClient).confirmBooking(eq(bookingId), anyLong());
        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success").andExpect(status().isServiceUnavailable());
        long paymentId = paymentIdForBooking();
        assertRetry(paymentId, 1, Duration.ofMillis(1));

        runRecoveryJob();
        assertRetry(paymentId, 2, Duration.ofMillis(2));
        runRecoveryJob();
        assertRetry(paymentId, 3, Duration.ofMillis(4));
        runRecoveryJob(); // 4th attempt = max-attempts: a person must look at it

        Payment stuck = payment(paymentId);
        assertThat(stuck.isNeedsAttention()).isTrue();
        assertThat(stuck.getNextRetryAt()).isNull();
        assertThat(stuck.getStatus()).isEqualTo(PaymentStatus.SUCCESS); // the money stays charged, no auto refund
        runRecoveryJob();
        verify(bookingClient, times(4)).confirmBooking(bookingId, paymentId); // no endless retries
    }

    @Test
    void permanentRefusalOfBookingServiceNeedsAttentionAtOnce() throws Exception {
        // the seat is sold but ticket-service refused the ticket: retrying cannot help, refunding would be wrong
        doThrow(new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "TICKET_ISSUE_REJECTED", "refused"))
                .when(bookingClient).confirmBooking(eq(bookingId), anyLong());

        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.bookingConfirmed").value(false))
                .andExpect(jsonPath("$.needsAttention").value(true))
                .andExpect(jsonPath("$.failureReason").value("TICKET_ISSUE_REJECTED"));

        runRecoveryJob();
        verify(bookingClient, times(1)).confirmBooking(eq(bookingId), anyLong());
        verify(paymentProvider, never()).refund(anyString(), anyLong(), anyString(),
                eq(PaymentProvider.refundKey(paymentIdForBooking())));
    }

    @Test
    void backgroundJobRefundsOnlyOnce() throws Exception {
        doThrow(new ServiceUnavailableException("BOOKING_SERVICE_UNAVAILABLE", "down"))
                .when(bookingClient).confirmBooking(eq(bookingId), anyLong());
        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success").andExpect(status().isServiceUnavailable());

        doThrow(new ConflictException("BOOKING_EXPIRED", "expired"))
                .when(bookingClient).confirmBooking(eq(bookingId), anyLong());
        runRecoveryJob();
        runRecoveryJob();

        mockMvc.perform(get("/api/payments/{id}", paymentIdForBooking()).with(user(USER)))
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.failureReason").value("BOOKING_EXPIRED"));
        verify(paymentProvider, times(1)).refund(anyString(), anyLong(), anyString(),
                eq(PaymentProvider.refundKey(paymentIdForBooking())));
    }

    @Test
    void bookingServiceRefundsAPaidBookingOnceAndIdempotently() throws Exception {
        String body = pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long paymentId = ((Number) JsonPath.read(body, "$.id")).longValue();

        refund(paymentId, bookingId + 1)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYMENT_BOOKING_MISMATCH"));
        refund(paymentId, bookingId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.failureReason").value("USER_REQUEST"));
        refund(paymentId, bookingId).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REFUNDED"));
        verify(paymentProvider, times(1)).refund(anyString(), eq(15_000_000L), eq("UZS"),
                eq(PaymentProvider.refundKey(paymentId)));
        mockMvc.perform(post("/internal/payments/{id}/refund", paymentId).with(service("seat-service"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":%d,\"reason\":\"USER_REQUEST\"}".formatted(bookingId)))
                .andExpect(status().isForbidden());
        refund(987_654_321L, bookingId).andExpect(status().isNotFound());
    }

    @Test
    void refundOfAPaidBookingThatFailsAtTheProviderIsRetriedByTheJob() throws Exception {
        String body = pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long paymentId = ((Number) JsonPath.read(body, "$.id")).longValue();
        doThrow(new IllegalStateException("provider down")).when(paymentProvider)
                .refund(anyString(), anyLong(), anyString(), anyString());

        refund(paymentId, bookingId).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REFUND_PENDING"));

        doCallRealMethod().when(paymentProvider).refund(anyString(), anyLong(), anyString(), anyString());
        runRecoveryJob();
        assertThat(payment(paymentId).getStatus()).isEqualTo(PaymentStatus.REFUNDED);
    }

    @Test
    void refundOfAPaymentThatNeededAttentionIsStillRetriedByTheJob() throws Exception {
        // the confirmation was refused for good (needs attention), later the booking is refunded anyway
        doThrow(new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "TICKET_ISSUE_REJECTED", "refused"))
                .when(bookingClient).confirmBooking(eq(bookingId), anyLong());
        String body = pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success")
                .andExpect(jsonPath("$.needsAttention").value(true)).andReturn().getResponse().getContentAsString();
        long paymentId = ((Number) JsonPath.read(body, "$.id")).longValue();
        doThrow(new IllegalStateException("provider down")).when(paymentProvider)
                .refund(anyString(), anyLong(), anyString(), anyString());

        refund(paymentId, bookingId).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REFUND_PENDING"));
        assertThat(payment(paymentId).isNeedsAttention()).isFalse(); // a new step: the job must pick it up

        doCallRealMethod().when(paymentProvider).refund(anyString(), anyLong(), anyString(), anyString());
        runRecoveryJob();
        assertThat(payment(paymentId).getStatus()).isEqualTo(PaymentStatus.REFUNDED);
    }

    @Test
    void paymentWithoutMoneyCannotBeRefunded() throws Exception {
        String body = pay(UUID.randomUUID().toString(), USER, bookingId, "tok_fail")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long paymentId = ((Number) JsonPath.read(body, "$.id")).longValue();

        refund(paymentId, bookingId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYMENT_NOT_REFUNDABLE"));
    }

    @Test
    void ownPaymentsAreListedNewestFirstWithPaging() throws Exception {
        String owner = "payer-" + UUID.randomUUID();
        long otherBooking = bookingId + 1;
        when(bookingClient.getBooking(otherBooking)).thenReturn(new BookingInfo(otherBooking, owner, 100L, "UZS",
                "PENDING"));
        when(bookingClient.getBooking(bookingId)).thenReturn(new BookingInfo(bookingId, owner, 100L, "UZS",
                "PENDING"));
        pay(UUID.randomUUID().toString(), owner, bookingId, "tok_fail").andExpect(status().isCreated());
        Thread.sleep(5);
        pay(UUID.randomUUID().toString(), owner, otherBooking, "tok_success").andExpect(status().isCreated());
        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success").andExpect(status().isNotFound());

        mockMvc.perform(get("/api/payments").param("size", "1").with(user(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.items[0].bookingId").value(otherBooking));
        mockMvc.perform(get("/api/payments").param("page", "1").param("size", "1").with(user(owner)))
                .andExpect(jsonPath("$.items[0].bookingId").value(bookingId))
                .andExpect(jsonPath("$.items[0].status").value("FAILED"));
        mockMvc.perform(get("/api/payments").param("size", "0").with(user(owner))).andExpect(status().isBadRequest());
    }

    @Test
    void cannotPayForSomeoneElsesBooking() throws Exception {
        pay(UUID.randomUUID().toString(), "intruder", bookingId, "tok_success")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));
    }

    @Test
    void paymentWithoutTokenReturns401() throws Exception {
        mockMvc.perform(post("/api/payments").header("Idempotency-Key", "k-1").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":1,\"cardToken\":\"tok_success\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void idempotencyKeyHeaderIsRequired() throws Exception {
        mockMvc.perform(post("/api/payments").with(user(USER)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":1,\"cardToken\":\"tok_success\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    @Test
    void concurrentRequestsWithSameKeyChargeOnlyOnce() throws Exception {
        String key = UUID.randomUUID().toString();
        CreatePaymentRequest request = new CreatePaymentRequest(bookingId, "tok_success");
        CountDownLatch start = new CountDownLatch(1);
        Set<Long> paymentIds = new HashSet<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            List<Future<PaymentService.PayResult>> futures = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return paymentService.pay(USER, key, request);
                }));
            }
            start.countDown();
            for (Future<PaymentService.PayResult> future : futures) {
                paymentIds.add(future.get().payment().id());
            }
        }
        assertThat(paymentIds).hasSize(1);
        verify(paymentProvider, times(1)).charge(anyLong(), anyString(), anyString(), anyString());
    }

    private void assertRetry(long paymentId, int retryCount, Duration delay) {
        Payment payment = payment(paymentId);
        assertThat(payment.getRetryCount()).isEqualTo(retryCount);
        assertThat(Duration.between(payment.getUpdatedAt(), payment.getNextRetryAt())).isEqualTo(delay);
    }

    /** Waits past the (millisecond) back-off, then runs the job once. */
    private void runRecoveryJob() throws InterruptedException {
        Thread.sleep(10);
        recoveryJob.recoverDuePayments();
    }

    private Payment payment(long id) {
        return paymentRepository.findById(id).orElseThrow();
    }

    private long paymentIdForBooking() {
        return paymentRepository.findAll().stream()
                .filter(p -> p.getBookingId().equals(bookingId))
                .findFirst().orElseThrow().getId();
    }

    private ResultActions refund(long paymentId, long booking) throws Exception {
        return mockMvc.perform(post("/internal/payments/{id}/refund", paymentId).with(service("booking-service"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"bookingId\":%d,\"reason\":\"USER_REQUEST\"}".formatted(booking)));
    }

    private ResultActions pay(String key, String user, long booking, String cardToken) throws Exception {
        return mockMvc.perform(post("/api/payments")
                .with(user(user))
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"bookingId\":%d,\"cardToken\":\"%s\"}".formatted(booking, cardToken)));
    }
}
