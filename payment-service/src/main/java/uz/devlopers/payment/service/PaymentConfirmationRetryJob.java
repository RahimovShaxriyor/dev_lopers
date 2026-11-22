package uz.devlopers.payment.service;

import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import uz.devlopers.payment.entity.Payment;
import uz.devlopers.payment.repository.PaymentRepository;

/**
 * Money was charged but booking-service could not confirm the booking (it was down or failed).
 * This job retries the confirmation in the background, so the booking does not stay PENDING
 * forever when the client never repeats the request. A 409/404 from booking-service leads to a refund.
 */
@Component
public class PaymentConfirmationRetryJob {

    private static final int BATCH_SIZE = 50;

    private final PaymentRepository paymentRepository;
    private final PaymentConfirmationService paymentConfirmationService;
    private final Clock clock;
    private final Duration minAge;

    public PaymentConfirmationRetryJob(PaymentRepository paymentRepository,
                                       PaymentConfirmationService paymentConfirmationService,
                                       Clock clock,
                                       @Value("${payment.confirmation-retry.min-age:PT30S}") Duration minAge) {
        this.paymentRepository = paymentRepository;
        this.paymentConfirmationService = paymentConfirmationService;
        this.clock = clock;
        this.minAge = minAge;
    }

    @Scheduled(fixedDelayString = "${payment.confirmation-retry.interval:PT30S}")
    public void retryUnconfirmedPayments() {
        for (Payment payment : paymentRepository.findUnconfirmed(clock.instant().minus(minAge), Limit.of(BATCH_SIZE))) {
            paymentConfirmationService.retryConfirmation(payment);
        }
    }
}
