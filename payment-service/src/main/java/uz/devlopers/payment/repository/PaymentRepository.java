package uz.devlopers.payment.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import uz.devlopers.payment.entity.Payment;
import uz.devlopers.payment.entity.PaymentStatus;

/**
 * Every status change is a conditional UPDATE, so a client retry and the recovery job working on the same payment
 * at the same time can never both apply a step (refund twice, fail a charged payment ...).
 * {@code next_retry_at} is set while background work is left: the recovery job picks payments whose time has come.
 */
public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Optional<Payment> findByUserIdAndIdempotencyKey(String userId, String idempotencyKey);

    Page<Payment> findByUserId(String userId, Pageable pageable);

    /** Payments with background work due (provider check, confirmation, refund, booking release). */
    @Query("""
            select p from Payment p
            where p.nextRetryAt <= :now
              and p.needsAttention = false
            order by p.nextRetryAt
            """)
    List<Payment> findDue(@Param("now") Instant now, Limit limit);

    /** PENDING -> SUCCESS. The confirmation is due at {@code nextRetryAt} in case this request dies before it. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Payment p
            set p.status = uz.devlopers.payment.entity.PaymentStatus.SUCCESS,
                p.providerReference = :reference,
                p.retryCount = 0,
                p.nextRetryAt = :nextRetryAt,
                p.updatedAt = :now,
                p.version = p.version + 1
            where p.id = :id
              and p.status = uz.devlopers.payment.entity.PaymentStatus.PENDING
            """)
    int markSucceeded(@Param("id") Long id, @Param("reference") String reference,
                      @Param("nextRetryAt") Instant nextRetryAt, @Param("now") Instant now);

    /** PENDING -> FAILED. A non-null {@code nextRetryAt} means the booking must still be released. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Payment p
            set p.status = uz.devlopers.payment.entity.PaymentStatus.FAILED,
                p.failureReason = :reason,
                p.retryCount = 0,
                p.nextRetryAt = :nextRetryAt,
                p.updatedAt = :now,
                p.version = p.version + 1
            where p.id = :id
              and p.status = uz.devlopers.payment.entity.PaymentStatus.PENDING
            """)
    int markFailed(@Param("id") Long id, @Param("reason") String reason,
                   @Param("nextRetryAt") Instant nextRetryAt, @Param("now") Instant now);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Payment p
            set p.bookingConfirmed = true,
                p.retryCount = 0,
                p.nextRetryAt = null,
                p.updatedAt = :now,
                p.version = p.version + 1
            where p.id = :id
              and p.status = uz.devlopers.payment.entity.PaymentStatus.SUCCESS
              and p.bookingConfirmed = false
            """)
    int markBookingConfirmed(@Param("id") Long id, @Param("now") Instant now);

    /** The booking rejected the charged payment: the money must go back (done right away, retried if it fails). */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Payment p
            set p.status = uz.devlopers.payment.entity.PaymentStatus.REFUND_PENDING,
                p.failureReason = :reason,
                p.retryCount = 0,
                p.needsAttention = false,
                p.nextRetryAt = :now,
                p.updatedAt = :now,
                p.version = p.version + 1
            where p.id = :id
              and p.status = uz.devlopers.payment.entity.PaymentStatus.SUCCESS
              and p.bookingConfirmed = false
            """)
    int markRefundPending(@Param("id") Long id, @Param("reason") String reason, @Param("now") Instant now);

    /**
     * booking-service refunds a paid booking (the user asked for it or the event was cancelled): the money goes
     * back whether or not this service has recorded the confirmation yet. Done right away, retried if it fails.
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Payment p
            set p.status = uz.devlopers.payment.entity.PaymentStatus.REFUND_PENDING,
                p.failureReason = :reason,
                p.retryCount = 0,
                p.needsAttention = false,
                p.nextRetryAt = :now,
                p.updatedAt = :now,
                p.version = p.version + 1
            where p.id = :id
              and p.status = uz.devlopers.payment.entity.PaymentStatus.SUCCESS
            """)
    int markRefundRequested(@Param("id") Long id, @Param("reason") String reason, @Param("now") Instant now);

    /**
     * The payment was given up as FAILED, but the provider charged it after all (its answer came late):
     * the money must go back.
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Payment p
            set p.status = uz.devlopers.payment.entity.PaymentStatus.REFUND_PENDING,
                p.providerReference = :reference,
                p.failureReason = 'LATE_CHARGE',
                p.retryCount = 0,
                p.needsAttention = false,
                p.nextRetryAt = :now,
                p.updatedAt = :now,
                p.version = p.version + 1
            where p.id = :id
              and p.status = uz.devlopers.payment.entity.PaymentStatus.FAILED
            """)
    int markLateChargeRefundPending(@Param("id") Long id, @Param("reference") String reference,
                                    @Param("now") Instant now);

    /** Only after the provider confirmed the refund. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Payment p
            set p.status = uz.devlopers.payment.entity.PaymentStatus.REFUNDED,
                p.retryCount = 0,
                p.nextRetryAt = null,
                p.updatedAt = :now,
                p.version = p.version + 1
            where p.id = :id
              and p.status = uz.devlopers.payment.entity.PaymentStatus.REFUND_PENDING
            """)
    int markRefunded(@Param("id") Long id, @Param("now") Instant now);

    /** The background step of a payment in {@code status} is done (e.g. the booking of a FAILED payment released). */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Payment p
            set p.retryCount = 0,
                p.nextRetryAt = null,
                p.updatedAt = :now,
                p.version = p.version + 1
            where p.id = :id
              and p.status = :status
            """)
    int finishBackgroundWork(@Param("id") Long id, @Param("status") PaymentStatus status, @Param("now") Instant now);

    /** Plans the next attempt of the background step (only if the payment is still in {@code status}). */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Payment p
            set p.retryCount = :retryCount,
                p.nextRetryAt = :nextRetryAt,
                p.updatedAt = :now,
                p.version = p.version + 1
            where p.id = :id
              and p.status = :status
            """)
    int scheduleRetry(@Param("id") Long id, @Param("status") PaymentStatus status, @Param("retryCount") int retryCount,
                      @Param("nextRetryAt") Instant nextRetryAt, @Param("now") Instant now);

    /** The background step gave up: a person must look at the payment (the first known reason is kept). */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Payment p
            set p.needsAttention = true,
                p.failureReason = coalesce(p.failureReason, :reason),
                p.retryCount = :retryCount,
                p.nextRetryAt = null,
                p.updatedAt = :now,
                p.version = p.version + 1
            where p.id = :id
              and p.status = :status
            """)
    int markNeedsAttention(@Param("id") Long id, @Param("status") PaymentStatus status, @Param("reason") String reason,
                           @Param("retryCount") int retryCount, @Param("now") Instant now);
}
