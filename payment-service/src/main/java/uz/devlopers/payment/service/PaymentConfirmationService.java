package uz.devlopers.payment.service;

import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.NotFoundException;
import uz.devlopers.common.exception.ServiceUnavailableException;
import uz.devlopers.payment.client.BookingClient;
import uz.devlopers.payment.entity.Payment;
import uz.devlopers.payment.repository.PaymentRepository;

/** Second half of a payment: confirming the booking in booking-service, or refunding. */
@Service
public class PaymentConfirmationService {

    private static final Logger log = LoggerFactory.getLogger(PaymentConfirmationService.class);

    private final PaymentRepository paymentRepository;
    private final BookingClient bookingClient;
    private final PaymentProvider paymentProvider;
    private final Clock clock;

    public PaymentConfirmationService(PaymentRepository paymentRepository,
                                      BookingClient bookingClient,
                                      PaymentProvider paymentProvider,
                                      Clock clock) {
        this.paymentRepository = paymentRepository;
        this.bookingClient = bookingClient;
        this.paymentProvider = paymentProvider;
        this.clock = clock;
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

    /**
     * Asks booking-service to confirm the booking of a charged payment. If the booking can no longer be
     * confirmed (409/404) the money is refunded; if booking-service is unreachable a 503 is thrown.
     */
    public Payment confirmBooking(Payment payment) {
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
}
