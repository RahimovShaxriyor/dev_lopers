package uz.devlopers.payment.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Metrics;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import uz.devlopers.common.exception.ApiException;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.NotFoundException;
import uz.devlopers.common.exception.ServiceUnavailableException;
import uz.devlopers.payment.client.BookingClient;
import uz.devlopers.payment.entity.Payment;
import uz.devlopers.payment.entity.PaymentStatus;
import uz.devlopers.payment.repository.PaymentRepository;

/**
 * Everything that happens after the provider's answer, both in the client's request and in {@link PaymentRecoveryJob}:
 * <pre>
 * PENDING        -> provider answer unknown: ask the provider by the key -> SUCCESS / FAILED (reconcile)
 * SUCCESS        -> confirm the booking; booking says 409/404 -> REFUND_PENDING; 422 -> NEEDS_ATTENTION
 * FAILED         -> release the booking (it was bound before the charge)
 * REFUND_PENDING -> refund with the provider -> REFUNDED only after the provider confirmed it
 * </pre>
 * A step that fails for a temporary reason is retried with exponential back-off ({@code retry_count},
 * {@code next_retry_at}); after {@code max-attempts} or on a permanent error the payment is marked
 * {@code needs_attention} and logged as NEEDS_ATTENTION for a person.
 */
@Service
public class PaymentConfirmationService {

    private static final Logger log = LoggerFactory.getLogger(PaymentConfirmationService.class);
    /** Prometheus: payments_needs_attention_total - alert when it grows. */
    private static final Counter NEEDS_ATTENTION = Counter.builder("payments.needs_attention")
            .description("Payments whose background work kept failing and need a person to look at them")
            .register(Metrics.globalRegistry);
    private static final int MAX_BACKOFF_DOUBLINGS = 20;

    private final PaymentRepository paymentRepository;
    private final BookingClient bookingClient;
    private final PaymentProvider paymentProvider;
    private final Clock clock;
    private final Duration baseDelay;
    private final Duration maxDelay;
    private final int maxAttempts;
    private final Duration pendingGiveUpAfter;

    public PaymentConfirmationService(PaymentRepository paymentRepository,
                                      BookingClient bookingClient,
                                      PaymentProvider paymentProvider,
                                      Clock clock,
                                      @Value("${payment.recovery.base-delay:PT30S}") Duration baseDelay,
                                      @Value("${payment.recovery.max-delay:PT30M}") Duration maxDelay,
                                      @Value("${payment.recovery.max-attempts:10}") int maxAttempts,
                                      @Value("${payment.recovery.pending-give-up-after:PT10M}") Duration pendingGiveUpAfter) {
        this.paymentRepository = paymentRepository;
        this.bookingClient = bookingClient;
        this.paymentProvider = paymentProvider;
        this.clock = clock;
        this.baseDelay = baseDelay;
        this.maxDelay = maxDelay;
        this.maxAttempts = maxAttempts;
        this.pendingGiveUpAfter = pendingGiveUpAfter;
    }

    /** Used by {@link PaymentRecoveryJob}: does the background step of a payment whose time has come. */
    public void recover(Payment payment) {
        try {
            switch (payment.getStatus()) {
                case PENDING -> reconcile(payment);
                case SUCCESS -> {
                    if (payment.isBookingConfirmed()) {
                        paymentRepository.finishBackgroundWork(payment.getId(), PaymentStatus.SUCCESS, clock.instant());
                    } else {
                        confirmBooking(payment);
                    }
                }
                case FAILED -> releaseBooking(payment);
                case REFUND_PENDING -> refund(payment);
                case REFUNDED -> paymentRepository.finishBackgroundWork(payment.getId(), PaymentStatus.REFUNDED,
                        clock.instant());
            }
        } catch (ServiceUnavailableException e) {
            // the next attempt is already planned
            log.info("Payment {} ({}): {}, will retry", payment.getId(), payment.getStatus(), e.getCode());
        }
    }

    /**
     * Applies the provider's answer to a PENDING payment and continues: SUCCESS confirms the booking, FAILED releases it.
     * Only the request that switches the status continues; a late SUCCESS for a payment already given up refunds it.
     */
    public Payment applyChargeResult(Payment payment, PaymentProvider.ChargeResult result) {
        Long id = payment.getId();
        Instant now = clock.instant();
        if (result.success()) {
            if (paymentRepository.markSucceeded(id, result.providerReference(), now.plus(baseDelay), now) == 1) {
                return confirmBooking(reload(id));
            }
            Payment current = reload(id);
            // release before the switch: the job never releases a REFUND_PENDING payment (a parallel request that loses
            // the switch may release once more after it: harmless, nothing to release)
            String unreleased = current.getStatus() == PaymentStatus.FAILED
                    && (current.isNeedsAttention() || current.getNextRetryAt() != null)
                    ? releaseBeforeLateChargeRefund(current) : null;
            if (current.getStatus() == PaymentStatus.FAILED
                    && paymentRepository.markLateChargeRefundPending(id, result.providerReference(), now) == 1) {
                if (unreleased != null) { // reported once, by the request that switched the status
                    if (!current.isNeedsAttention()) { // a release given up before was counted then
                        NEEDS_ATTENTION.increment();
                    }
                    log.error("NEEDS_ATTENTION payment={} booking={} status=REFUND_PENDING"
                            + " reason=BOOKING_RELEASE_UNFINISHED ({}, payment failed with {}), the late charge will be"
                            + " refunded", id, current.getBookingId(), unreleased, current.getFailureReason());
                }
                log.error("Payment {} was given up as FAILED but the provider charged it ({}): refunding",
                        id, result.providerReference());
                return refund(reload(id));
            }
            return reload(id); // another request applied the answer first (current may be old: the release took time)
        }
        if (paymentRepository.markFailed(id, result.failureReason(), now, now) == 1) {
            return releaseBooking(reload(id));
        }
        return reload(id);
    }

    /**
     * PENDING payment, the provider's answer is unknown: asks the provider by our key. The provider does not know the
     * charge at all -> after {@code pending-give-up-after} it never arrived -> FAILED (a late charge is refunded).
     */
    public Payment reconcile(Payment payment) {
        Optional<PaymentProvider.ChargeResult> known;
        try {
            known = paymentProvider.status(PaymentProvider.chargeKey(payment.getId()));
        } catch (RuntimeException e) {
            log.warn("Payment {}: provider status check failed: {}", payment.getId(), e.getMessage());
            return scheduleRetry(payment, "PROVIDER_UNAVAILABLE");
        }
        if (known.isPresent()) {
            return applyChargeResult(payment, known.get());
        }
        Instant now = clock.instant();
        Instant giveUpAt = payment.getCreatedAt().plus(pendingGiveUpAfter);
        if (now.isBefore(giveUpAt)) {
            // the charge may still be on its way (the first request is still running): look again later
            Instant next = now.plus(baseDelay).isBefore(giveUpAt) ? now.plus(baseDelay) : giveUpAt;
            paymentRepository.scheduleRetry(payment.getId(), PaymentStatus.PENDING, payment.getRetryCount(), next, now);
            return reload(payment.getId());
        }
        log.warn("Payment {}: the provider never received the charge, marking it FAILED", payment.getId());
        return applyChargeResult(payment, PaymentProvider.ChargeResult.failure("PROVIDER_NO_ANSWER"));
    }

    /**
     * Asks booking-service to confirm the booking of a charged payment. If the booking can no longer be confirmed
     * (409/404) the money is refunded; if booking-service refused for good (422) the payment needs attention;
     * if it is unreachable the next attempt is planned and a 503 is thrown.
     */
    public Payment confirmBooking(Payment payment) {
        Long id = payment.getId();
        try {
            bookingClient.confirmBooking(payment.getBookingId(), id);
            paymentRepository.markBookingConfirmed(id, clock.instant());
        } catch (ConflictException | NotFoundException e) {
            // the booking can no longer be confirmed (expired, cancelled, seat lost): give the money back.
            // Only the request that switches the status refunds, so parallel retries never refund twice.
            if (paymentRepository.markRefundPending(id, e.getCode(), clock.instant()) == 1) {
                log.warn("Payment {}: booking {} rejected confirmation with {}, refunding",
                        id, payment.getBookingId(), e.getCode());
                return refund(reload(id));
            }
        } catch (ServiceUnavailableException e) {
            log.warn("Payment {} succeeded but booking {} is not confirmed yet: {}",
                    id, payment.getBookingId(), e.getMessage());
            scheduleRetry(payment, e.getCode());
            throw new ServiceUnavailableException("BOOKING_CONFIRMATION_PENDING",
                    "Payment " + id + " succeeded but the booking could not be confirmed yet. "
                            + "It will be retried automatically; you can also retry with the same Idempotency-Key.");
        } catch (ApiException e) {
            // e.g. 422 TICKET_ISSUE_REJECTED: the seat is sold, the money must not go back automatically
            markNeedsAttention(payment, e.getCode(), payment.getRetryCount() + 1);
        }
        return reload(id);
    }

    /** REFUND_PENDING -> REFUNDED, only after the provider confirmed the refund. Safe to repeat (same refund key). */
    public Payment refund(Payment payment) {
        Long id = payment.getId();
        try {
            paymentProvider.refund(payment.getProviderReference(), payment.getAmountMinor(), payment.getCurrency(),
                    PaymentProvider.refundKey(id));
        } catch (RuntimeException e) {
            log.warn("Payment {}: refund failed, will retry: {}", id, e.getMessage());
            return scheduleRetry(payment, "REFUND_FAILED");
        }
        if (paymentRepository.markRefunded(id, clock.instant()) == 1) {
            log.warn("Payment {} refunded ({} {}), reason {}", id, payment.getAmountMinor(), payment.getCurrency(),
                    payment.getFailureReason());
        }
        return reload(id);
    }

    /**
     * The booking release of the FAILED payment was still due (or given up), but the payment now leaves FAILED, so
     * the job will not release it any more: one more try now; if booking-service still refuses, a person must do it.
     * Releasing twice is harmless (nothing to release = done). Never throws: the refund must follow in any case.
     *
     * @return null when released, otherwise why not
     */
    private String releaseBeforeLateChargeRefund(Payment failed) {
        try {
            bookingClient.releasePayment(failed.getBookingId(), failed.getId());
            return null;
        } catch (NotFoundException | ConflictException e) {
            return null; // no such booking or nothing to release: done
        } catch (ApiException e) {
            log.warn("Payment {}: booking {} not released: {}", failed.getId(), failed.getBookingId(), e.getCode());
            return e.getCode();
        } catch (RuntimeException e) {
            log.error("Payment {}: booking {} not released", failed.getId(), failed.getBookingId(), e);
            return "BOOKING_RELEASE_ERROR";
        }
    }

    /** FAILED payment: unbind it from the booking so the booking can be paid again, cancelled or expire. */
    public Payment releaseBooking(Payment payment) {
        Long id = payment.getId();
        try {
            bookingClient.releasePayment(payment.getBookingId(), id);
        } catch (NotFoundException | ConflictException e) {
            // no such booking or nothing to release: done
        } catch (ApiException e) {
            log.warn("Payment {}: booking {} not released yet: {}", id, payment.getBookingId(), e.getCode());
            return scheduleRetry(payment, e.getCode());
        }
        paymentRepository.finishBackgroundWork(id, PaymentStatus.FAILED, clock.instant());
        return reload(id);
    }

    /** One more failed attempt: the next one after base-delay * 2^(attempt - 1) (at most max-delay), or give up. */
    private Payment scheduleRetry(Payment payment, String reason) {
        int attempts = payment.getRetryCount() + 1;
        if (attempts >= maxAttempts) {
            markNeedsAttention(payment, reason, attempts);
        } else {
            Instant now = clock.instant();
            paymentRepository.scheduleRetry(payment.getId(), payment.getStatus(), attempts, now.plus(backoff(attempts)), now);
        }
        return reload(payment.getId());
    }

    private void markNeedsAttention(Payment payment, String reason, int attempts) {
        if (paymentRepository.markNeedsAttention(payment.getId(), payment.getStatus(), reason, attempts,
                clock.instant()) == 1) {
            // a stable marker for log alerts, and a counter for metric alerts
            NEEDS_ATTENTION.increment();
            log.error("NEEDS_ATTENTION payment={} booking={} status={} attempts={} reason={}",
                    payment.getId(), payment.getBookingId(), payment.getStatus(), attempts, reason);
        }
    }

    private Duration backoff(int attempt) {
        Duration delay = baseDelay.multipliedBy(1L << Math.min(attempt - 1, MAX_BACKOFF_DOUBLINGS));
        return delay.compareTo(maxDelay) > 0 ? maxDelay : delay;
    }

    private Payment reload(Long id) {
        return paymentRepository.findById(id).orElseThrow();
    }
}
