package uz.devlopers.payment.service;

import java.time.Clock;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.devlopers.payment.client.BookingClient;
import uz.devlopers.payment.client.BookingInfo;
import uz.devlopers.payment.dto.CreatePaymentRequest;
import uz.devlopers.payment.dto.PaymentResponse;
import uz.devlopers.payment.entity.Payment;
import uz.devlopers.payment.entity.PaymentStatus;
import uz.devlopers.payment.exception.ApiException;
import uz.devlopers.payment.exception.ConflictException;
import uz.devlopers.payment.exception.NotFoundException;
import uz.devlopers.payment.exception.ServiceUnavailableException;
import uz.devlopers.payment.mapper.PaymentMapper;
import uz.devlopers.payment.repository.PaymentRepository;

/**
 * Payment flow:
 * <pre>
 * 1. Same Idempotency-Key again?      -> return the stored payment (and finish confirmation if needed)
 * 2. Check booking in booking-service -> must be PENDING, not expired, owned by the user
 * 3. Save payment PENDING             -> UNIQUE(idempotency_key) + one active payment per booking
 * 4. Charge with the provider         -> SUCCESS or FAILED
 * 5. SUCCESS: confirm the booking     -> booking says 409 (expired / taken)? refund -> REFUNDED
 * </pre>
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository paymentRepository;
    private final PaymentMapper paymentMapper;
    private final BookingClient bookingClient;
    private final PaymentProvider paymentProvider;
    private final Clock clock;

    public PaymentService(PaymentRepository paymentRepository,
                          PaymentMapper paymentMapper,
                          BookingClient bookingClient,
                          PaymentProvider paymentProvider,
                          Clock clock) {
        this.paymentRepository = paymentRepository;
        this.paymentMapper = paymentMapper;
        this.bookingClient = bookingClient;
        this.paymentProvider = paymentProvider;
        this.clock = clock;
    }

    public PayResult pay(String userId, String idempotencyKey, CreatePaymentRequest request) {
        Optional<Payment> existing = paymentRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            return new PayResult(replay(existing.get(), userId, request), false);
        }

        BookingInfo booking = bookingClient.getBooking(request.bookingId());
        checkPayable(booking, userId);

        Payment payment;
        try {
            payment = paymentRepository.saveAndFlush(newPayment(userId, idempotencyKey, booking));
        } catch (DataIntegrityViolationException e) {
            Optional<Payment> sameKey = paymentRepository.findByIdempotencyKey(idempotencyKey);
            if (sameKey.isPresent()) {
                // the same request arrived twice at the same moment
                return new PayResult(replay(sameKey.get(), userId, request), false);
            }
            throw new ConflictException("PAYMENT_ALREADY_EXISTS",
                    "Booking " + request.bookingId() + " already has a pending or successful payment");
        }

        PaymentProvider.ChargeResult charge = paymentProvider.charge(
                payment.getAmountMinor(), payment.getCurrency(), request.cardToken(), idempotencyKey);
        if (charge.success()) {
            payment.setStatus(PaymentStatus.SUCCESS);
            payment.setProviderReference(charge.providerReference());
        } else {
            payment.setStatus(PaymentStatus.FAILED);
            payment.setFailureReason(charge.failureReason());
        }
        payment = save(payment);

        if (payment.getStatus() == PaymentStatus.SUCCESS) {
            payment = confirmBooking(payment);
        }
        return new PayResult(paymentMapper.toResponse(payment), true);
    }

    @Transactional(readOnly = true)
    public PaymentResponse get(Long id, String userId) {
        return paymentRepository.findById(id)
                .filter(payment -> payment.getUserId().equals(userId))
                .map(paymentMapper::toResponse)
                .orElseThrow(() -> new NotFoundException("PAYMENT_NOT_FOUND", "Payment " + id + " not found"));
    }

    private PaymentResponse replay(Payment payment, String userId, CreatePaymentRequest request) {
        if (!payment.getUserId().equals(userId) || !payment.getBookingId().equals(request.bookingId())) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "IDEMPOTENCY_KEY_REUSED",
                    "This Idempotency-Key was already used for a different request");
        }
        if (payment.getStatus() == PaymentStatus.SUCCESS && !payment.isBookingConfirmed()) {
            // the previous attempt charged the money but could not reach booking-service: finish it now
            payment = confirmBooking(payment);
        }
        return paymentMapper.toResponse(payment);
    }

    /** Used by {@link PaymentConfirmationRetryJob}: finishes confirmation of a charged payment. */
    public void retryConfirmation(Payment payment) {
        try {
            confirmBooking(payment);
        } catch (ServiceUnavailableException e) {
            paymentRepository.markRetryAttempt(payment.getId(), clock.instant());
            log.info("Payment {}: booking {} still cannot be confirmed, will retry", payment.getId(),
                    payment.getBookingId());
        }
    }

    private Payment confirmBooking(Payment payment) {
        try {
            bookingClient.confirmBooking(payment.getBookingId(), payment.getId());
            paymentRepository.markBookingConfirmed(payment.getId(), clock.instant());
        } catch (ConflictException | NotFoundException e) {
            // the booking can no longer be confirmed (expired, cancelled, seat lost): give the money back.
            // Only the request that switches the status refunds, so parallel retries never refund twice.
            if (paymentRepository.markRefunded(payment.getId(), e.getCode(), clock.instant()) == 1) {
                paymentProvider.refund(payment.getProviderReference(), payment.getAmountMinor(),
                        payment.getCurrency());
                log.warn("Payment {} refunded: booking {} rejected confirmation with {}",
                        payment.getId(), payment.getBookingId(), e.getCode());
            }
        } catch (ServiceUnavailableException e) {
            log.warn("Payment {} succeeded but booking {} is not confirmed yet: {}",
                    payment.getId(), payment.getBookingId(), e.getMessage());
            throw new ServiceUnavailableException("BOOKING_CONFIRMATION_PENDING",
                    "Payment " + payment.getId() + " succeeded but the booking could not be confirmed yet. "
                            + "It will be retried automatically; you can also retry with the same Idempotency-Key.");
        }
        return paymentRepository.findById(payment.getId()).orElseThrow();
    }

    private void checkPayable(BookingInfo booking, String userId) {
        if (!userId.equals(booking.userId())) {
            throw new NotFoundException("BOOKING_NOT_FOUND", "Booking " + booking.id() + " not found");
        }
        if (!"PENDING".equals(booking.status())) {
            throw new ConflictException("BOOKING_NOT_PAYABLE", "Booking " + booking.id() + " is " + booking.status());
        }
        if (booking.expiresAt() == null || !booking.expiresAt().isAfter(clock.instant())) {
            throw new ConflictException("BOOKING_EXPIRED", "Booking " + booking.id() + " has expired");
        }
    }

    private Payment newPayment(String userId, String idempotencyKey, BookingInfo booking) {
        Payment payment = new Payment();
        payment.setBookingId(booking.id());
        payment.setUserId(userId);
        payment.setAmountMinor(booking.amountMinor());
        payment.setCurrency(booking.currency());
        payment.setStatus(PaymentStatus.PENDING);
        payment.setIdempotencyKey(idempotencyKey);
        payment.setCreatedAt(clock.instant());
        payment.setUpdatedAt(clock.instant());
        return payment;
    }

    private Payment save(Payment payment) {
        payment.setUpdatedAt(clock.instant());
        return paymentRepository.saveAndFlush(payment);
    }

    /** @param created true for a new payment (201), false for an idempotent replay (200) */
    public record PayResult(PaymentResponse payment, boolean created) {
    }
}
