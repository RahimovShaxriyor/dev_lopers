package uz.devlopers.payment.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static uz.devlopers.common.security.TestJwts.user;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.ServiceUnavailableException;
import uz.devlopers.payment.TestcontainersConfiguration;
import uz.devlopers.payment.client.BookingClient;
import uz.devlopers.payment.client.BookingInfo;
import uz.devlopers.payment.dto.CreatePaymentRequest;
import uz.devlopers.payment.repository.PaymentRepository;
import uz.devlopers.payment.service.MockPaymentProvider;
import uz.devlopers.payment.service.PaymentConfirmationRetryJob;
import uz.devlopers.payment.service.PaymentService;

/** Real PostgreSQL; booking-service is a Mockito mock; the mock provider is spied to count charges. */
@SpringBootTest(properties = {"payment.scheduling.enabled=false", "payment.confirmation-retry.min-age=PT0S",
        "security.service-client.client-secret=test-secret"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PaymentIntegrationTest {

    private static final String USER = "user-7";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private PaymentConfirmationRetryJob retryJob;

    @MockitoBean
    private BookingClient bookingClient;

    @MockitoSpyBean
    private MockPaymentProvider paymentProvider;

    private long bookingId;

    @BeforeEach
    void setUp() {
        bookingId = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        when(bookingClient.getBooking(bookingId)).thenReturn(new BookingInfo(bookingId, USER, 15_000_000L, "UZS",
                "PENDING", Instant.now().plus(10, ChronoUnit.MINUTES)));
    }

    @Test
    void successfulPaymentConfirmsBookingAndReplayReturnsSamePayment() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = pay(key, USER, bookingId, "tok_success")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.amountMinor").value(15_000_000))
                .andExpect(jsonPath("$.bookingConfirmed").value(true))
                .andReturn().getResponse().getContentAsString();
        long paymentId = ((Number) JsonPath.read(body, "$.id")).longValue();
        verify(bookingClient).confirmBooking(bookingId, paymentId);

        pay(key, USER, bookingId, "tok_success")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(paymentId));
        verify(paymentProvider, times(1)).charge(anyLong(), anyString(), anyString(), eq(key));

        mockMvc.perform(get("/api/payments/{id}", paymentId).with(user(USER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCESS"));
        mockMvc.perform(get("/api/payments/{id}", paymentId).with(user("someone-else")))
                .andExpect(status().isNotFound());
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
    void declinedPaymentCanBeRetriedWithNewKey() throws Exception {
        pay(UUID.randomUUID().toString(), USER, bookingId, MockPaymentProvider.DECLINED_TOKEN)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.failureReason").value("CARD_DECLINED"));

        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCESS"));
    }

    @Test
    void secondSuccessfulPaymentForSameBookingIsRejected() throws Exception {
        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success").andExpect(status().isCreated());
        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYMENT_ALREADY_EXISTS"));
    }

    @Test
    void paymentIsRefundedWhenBookingCannotBeConfirmed() throws Exception {
        doThrow(new ConflictException("BOOKING_EXPIRED", "expired"))
                .when(bookingClient).confirmBooking(eq(bookingId), anyLong());

        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.failureReason").value("BOOKING_EXPIRED"));
        verify(paymentProvider).refund(anyString(), eq(15_000_000L), eq("UZS"));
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
        verify(paymentProvider, times(1)).charge(anyLong(), anyString(), anyString(), eq(key));
    }

    @Test
    void backgroundJobFinishesConfirmationWithoutClientRetry() throws Exception {
        doThrow(new ServiceUnavailableException("BOOKING_SERVICE_UNAVAILABLE", "down"))
                .when(bookingClient).confirmBooking(eq(bookingId), anyLong());
        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success")
                .andExpect(status().isServiceUnavailable());

        doNothing().when(bookingClient).confirmBooking(eq(bookingId), anyLong());
        retryJob.retryUnconfirmedPayments();

        long paymentId = paymentIdForBooking();
        mockMvc.perform(get("/api/payments/{id}", paymentId).with(user(USER)))
                .andExpect(jsonPath("$.status").value("SUCCESS"))
                .andExpect(jsonPath("$.bookingConfirmed").value(true));
    }

    @Test
    void failedRetryMovesPaymentToEndOfQueue() throws Exception {
        doThrow(new ServiceUnavailableException("BOOKING_SERVICE_UNAVAILABLE", "down"))
                .when(bookingClient).confirmBooking(eq(bookingId), anyLong());
        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success").andExpect(status().isServiceUnavailable());
        Instant before = paymentRepository.findById(paymentIdForBooking()).orElseThrow().getUpdatedAt();

        retryJob.retryUnconfirmedPayments();

        assertThat(paymentRepository.findById(paymentIdForBooking()).orElseThrow().getUpdatedAt()).isAfter(before);
    }

    @Test
    void backgroundJobRefundsOnlyOnce() throws Exception {
        doThrow(new ServiceUnavailableException("BOOKING_SERVICE_UNAVAILABLE", "down"))
                .when(bookingClient).confirmBooking(eq(bookingId), anyLong());
        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success").andExpect(status().isServiceUnavailable());

        doThrow(new ConflictException("BOOKING_EXPIRED", "expired"))
                .when(bookingClient).confirmBooking(eq(bookingId), anyLong());
        retryJob.retryUnconfirmedPayments();
        retryJob.retryUnconfirmedPayments();

        mockMvc.perform(get("/api/payments/{id}", paymentIdForBooking()).with(user(USER)))
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.failureReason").value("BOOKING_EXPIRED"));
        verify(paymentProvider, times(1)).refund(anyString(), anyLong(), anyString());
    }

    @Test
    void cannotPayForSomeoneElsesBooking() throws Exception {
        pay(UUID.randomUUID().toString(), "intruder", bookingId, "tok_success")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BOOKING_NOT_FOUND"));
    }

    @Test
    void expiredBookingCannotBePaid() throws Exception {
        when(bookingClient.getBooking(bookingId)).thenReturn(new BookingInfo(bookingId, USER, 100L, "UZS",
                "PENDING", Instant.now().minusSeconds(1)));
        pay(UUID.randomUUID().toString(), USER, bookingId, "tok_success")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_EXPIRED"));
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
        verify(paymentProvider, times(1)).charge(anyLong(), anyString(), anyString(), eq(key));
    }

    private long paymentIdForBooking() {
        return paymentRepository.findAll().stream()
                .filter(p -> p.getBookingId().equals(bookingId))
                .findFirst().orElseThrow().getId();
    }

    private ResultActions pay(String key, String user, long booking, String cardToken) throws Exception {
        return mockMvc.perform(post("/api/payments")
                .with(user(user))
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"bookingId\":%d,\"cardToken\":\"%s\"}".formatted(booking, cardToken)));
    }
}
