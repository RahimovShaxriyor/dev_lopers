package uz.devlopers.payment.service;

import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import uz.devlopers.payment.entity.Payment;
import uz.devlopers.payment.repository.PaymentRepository;

/**
 * Finishes payments that the client's request could not finish, so nothing stays half done when the client never
 * comes back: a lost provider answer (PENDING), a charged but unconfirmed booking, a refund that failed, a booking
 * that is still bound to a failed payment. Each payment is picked when its {@code next_retry_at} has come
 * (exponential back-off, see {@link PaymentConfirmationService}).
 */
@Component
public class PaymentRecoveryJob {

    private static final Logger log = LoggerFactory.getLogger(PaymentRecoveryJob.class);
    private static final int BATCH_SIZE = 50;

    private final PaymentRepository paymentRepository;
    private final PaymentConfirmationService paymentConfirmationService;
    private final Clock clock;

    public PaymentRecoveryJob(PaymentRepository paymentRepository,
                              PaymentConfirmationService paymentConfirmationService,
                              Clock clock) {
        this.paymentRepository = paymentRepository;
        this.paymentConfirmationService = paymentConfirmationService;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${payment.recovery.interval:PT30S}")
    public void recoverDuePayments() {
        for (Payment payment : paymentRepository.findDue(clock.instant(), Limit.of(BATCH_SIZE))) {
            try {
                paymentConfirmationService.recover(payment);
            } catch (RuntimeException e) {
                // one broken payment must not stop the others; it stays due and is tried on the next run
                log.error("Payment {}: background step failed", payment.getId(), e);
            }
        }
    }
}
