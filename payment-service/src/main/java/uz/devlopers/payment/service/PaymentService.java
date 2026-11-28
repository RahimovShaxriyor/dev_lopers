package uz.devlopers.payment.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.devlopers.common.exception.ApiException;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.NotFoundException;
import uz.devlopers.common.exception.ServiceUnavailableException;
import uz.devlopers.payment.client.BookingClient;
import uz.devlopers.payment.client.BookingInfo;
import uz.devlopers.payment.dto.CreatePaymentRequest;
import uz.devlopers.payment.dto.PageResponse;
import uz.devlopers.payment.dto.PaymentResponse;
import uz.devlopers.payment.entity.Payment;
import uz.devlopers.payment.entity.PaymentStatus;
import uz.devlopers.payment.mapper.PaymentMapper;
import uz.devlopers.payment.repository.PaymentRepository;

/**
 * Payment flow:
 * <pre>
 * 1. Same user + Idempotency-Key again? -> return the stored payment (and finish it if it is half done)
 * 2. Check booking in booking-service   -> must be PENDING and owned by the user
 * 3. Save payment PENDING               -> UNIQUE(user_id, idempotency_key) + one active payment per booking
 * 4. Start payment in booking-service   -> booking checks its deadline by its own clock, binds the payment and
 *                                          extends the booking and the seat hold; refused -> FAILED, no charge
 * 5. Charge with the provider           -> SUCCESS or FAILED (booking released); no answer -> stays PENDING,
 *                                          the recovery job asks the provider later
 * 6. SUCCESS: confirm the booking       -> booking says 409 (expired / taken)? refund -> REFUNDED
 * </pre>
 * A paid booking that is refunded later (by its owner or because the event was cancelled) asks for the refund
 * through {@link #refund} (booking-service, ADR 0011).
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository paymentRepository;
    private final PaymentMapper paymentMapper;
    private final BookingClient bookingClient;
    private final PaymentProvider paymentProvider;
    private final PaymentConfirmationService paymentConfirmationService;
    private final Clock clock;
    private final Duration pendingCheckAfter;

    public PaymentService(PaymentRepository paymentRepository,
                          PaymentMapper paymentMapper,
                          BookingClient bookingClient,
                          PaymentProvider paymentProvider,
                          PaymentConfirmationService paymentConfirmationService,
                          Clock clock,
                          @Value("${payment.recovery.pending-check-after:PT1M}") Duration pendingCheckAfter) {
        this.paymentRepository = paymentRepository;
        this.paymentMapper = paymentMapper;
        this.bookingClient = bookingClient;
        this.paymentProvider = paymentProvider;
        this.paymentConfirmationService = paymentConfirmationService;
        this.clock = clock;
        this.pendingCheckAfter = pendingCheckAfter;
    }

    public PayResult pay(String userId, String idempotencyKey, CreatePaymentRequest request) {
        Optional<Payment> existing = paymentRepository.findByUserIdAndIdempotencyKey(userId, idempotencyKey);
        if (existing.isPresent()) {
            return new PayResult(replay(existing.get(), request), false);
        }

        BookingInfo booking = bookingClient.getBooking(request.bookingId());
        checkPayable(booking, userId);

        Payment payment;
        try {
            payment = paymentRepository.saveAndFlush(newPayment(userId, idempotencyKey, booking));
        } catch (DataIntegrityViolationException e) {
            Optional<Payment> sameKey = paymentRepository.findByUserIdAndIdempotencyKey(userId, idempotencyKey);
            if (sameKey.isPresent()) {
                // the same request arrived twice at the same moment
                return new PayResult(replay(sameKey.get(), request), false);
            }
            throw new ConflictException("PAYMENT_ALREADY_EXISTS",
                    "Booking " + request.bookingId() + " already has a pending or successful payment");
        }

        startPayment(payment);
        return new PayResult(paymentMapper.toResponse(charge(payment, request.cardToken())), true);
    }

    @Transactional(readOnly = true)
    public PaymentResponse get(Long id, String userId) {
        return paymentRepository.findById(id)
                .filter(payment -> payment.getUserId().equals(userId))
                .map(paymentMapper::toResponse)
                .orElseThrow(() -> new NotFoundException("PAYMENT_NOT_FOUND", "Payment " + id + " not found"));
    }

    /** The caller's own payments, newest first. */
    @Transactional(readOnly = true)
    public PageResponse<PaymentResponse> listOwn(String userId, int page, int size) {
        PageRequest pageRequest = PageRequest.of(page, size, Sort.by("createdAt").descending().and(Sort.by("id").descending()));
        return PageResponse.of(paymentRepository.findByUserId(userId, pageRequest), paymentMapper::toResponse);
    }

    /**
     * booking-service refunds the paid booking {@code bookingId}: SUCCESS -> REFUND_PENDING, then the provider
     * refund (key {@code refund-<id>}); if the provider fails, the recovery job repeats it. Idempotent: REFUND_PENDING
     * and REFUNDED are returned as they are. 404 PAYMENT_NOT_FOUND, 409 PAYMENT_BOOKING_MISMATCH,
     * 409 PAYMENT_NOT_REFUNDABLE (no money was taken: PENDING or FAILED).
     */
    public PaymentResponse refund(Long id, Long bookingId, String reason) {
        Payment payment = paymentRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("PAYMENT_NOT_FOUND", "Payment " + id + " not found"));
        if (!payment.getBookingId().equals(bookingId)) {
            throw new ConflictException("PAYMENT_BOOKING_MISMATCH",
                    "Payment " + id + " does not belong to booking " + bookingId);
        }
        if (payment.getStatus() == PaymentStatus.SUCCESS
                && paymentRepository.markRefundRequested(id, reason, clock.instant()) == 1) {
            log.info("Payment {}: booking {} is refunded ({})", id, bookingId, reason);
            payment = paymentConfirmationService.refund(reload(id));
        } else {
            payment = reload(id); // a parallel request (or the recovery job) changed it first
        }
        if (payment.getStatus() != PaymentStatus.REFUND_PENDING && payment.getStatus() != PaymentStatus.REFUNDED) {
            throw new ConflictException("PAYMENT_NOT_REFUNDABLE",
                    "Payment " + id + " is " + payment.getStatus() + ", no money to refund");
        }
        return paymentMapper.toResponse(payment);
    }

    /**
     * Booking-service binds the payment before any money is taken. If it refuses, the payment is FAILED with its
     * reason and nothing is charged. If it cannot be reached, it may still have bound the payment, so the
     * booking is released (now or by the recovery job).
     */
    private void startPayment(Payment payment) {
        Instant now = clock.instant();
        try {
            bookingClient.startPayment(payment.getBookingId(), payment.getId());
        } catch (ConflictException | NotFoundException e) {
            paymentRepository.markFailed(payment.getId(), e.getCode(), null, now);
            throw e;
        } catch (ApiException e) {
            if (paymentRepository.markFailed(payment.getId(), e.getCode(), now, now) == 1) {
                paymentConfirmationService.releaseBooking(reload(payment.getId()));
            }
            throw e;
        }
    }

    private Payment charge(Payment payment, String cardToken) {
        PaymentProvider.ChargeResult result;
        try {
            result = paymentProvider.charge(payment.getAmountMinor(), payment.getCurrency(), cardToken,
                    PaymentProvider.chargeKey(payment.getId()));
        } catch (RuntimeException e) {
            // No answer: the money may or may not be taken. The payment stays PENDING; the recovery job (or a retry
            // with the same Idempotency-Key) asks the provider by our key. Its next_retry_at was set on creation.
            log.warn("Payment {}: provider did not answer, outcome unknown: {}", payment.getId(), e.getMessage());
            return reload(payment.getId());
        }
        try {
            return paymentConfirmationService.applyChargeResult(payment, result);
        } catch (ServiceUnavailableException e) {
            throw e;
        } catch (RuntimeException e) {
            // e.g. the database failed after the charge: the payment is still PENDING and is reconciled later
            log.error("Payment {}: could not store the provider's answer, it will be reconciled", payment.getId(), e);
            throw new ServiceUnavailableException("PAYMENT_PENDING",
                    "Payment " + payment.getId() + " is being processed. Retry with the same Idempotency-Key.");
        }
    }

    private PaymentResponse replay(Payment payment, CreatePaymentRequest request) {
        if (!payment.getBookingId().equals(request.bookingId())) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "IDEMPOTENCY_KEY_REUSED",
                    "This Idempotency-Key was already used for a different request");
        }
        if (payment.getStatus() == PaymentStatus.PENDING) {
            // the first attempt got no answer from the provider (or is still running): ask the provider now
            payment = paymentConfirmationService.reconcile(payment);
        } else if (payment.getStatus() == PaymentStatus.SUCCESS && !payment.isBookingConfirmed()
                && !payment.isNeedsAttention()) {
            // the previous attempt charged the money but could not reach booking-service: finish it now
            payment = paymentConfirmationService.confirmBooking(payment);
        }
        return paymentMapper.toResponse(payment);
    }

    /** The deadline is NOT checked here: booking-service decides by its own clock in start-payment. */
    private void checkPayable(BookingInfo booking, String userId) {
        if (!userId.equals(booking.userId())) {
            throw new NotFoundException("BOOKING_NOT_FOUND", "Booking " + booking.id() + " not found");
        }
        if (!booking.isPending()) {
            throw new ConflictException("BOOKING_NOT_PAYABLE", "Booking " + booking.id() + " is " + booking.status());
        }
    }

    private Payment newPayment(String userId, String idempotencyKey, BookingInfo booking) {
        Instant now = clock.instant();
        Payment payment = new Payment();
        payment.setBookingId(booking.id());
        payment.setUserId(userId);
        payment.setAmountMinor(booking.amountMinor());
        payment.setCurrency(booking.currency());
        payment.setStatus(PaymentStatus.PENDING);
        payment.setIdempotencyKey(idempotencyKey);
        // if this request dies before the provider's answer is stored, the recovery job looks at it then
        payment.setNextRetryAt(now.plus(pendingCheckAfter));
        payment.setCreatedAt(now);
        payment.setUpdatedAt(now);
        return payment;
    }

    private Payment reload(Long id) {
        return paymentRepository.findById(id).orElseThrow();
    }

    /** @param created true for a new payment (201), false for an idempotent replay (200) */
    public record PayResult(PaymentResponse payment, boolean created) {
    }
}
