package uz.devlopers.payment.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import uz.devlopers.payment.entity.Payment;

/**
 * Status changes after the charge are conditional UPDATEs, so two parallel retries of the same
 * payment cannot both refund it or fail with an optimistic-lock error.
 */
public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Optional<Payment> findByIdempotencyKey(String idempotencyKey);

    /** Charged payments whose booking is still not confirmed (booking-service was unreachable). */
    @Query("""
            select p from Payment p
            where p.status = uz.devlopers.payment.entity.PaymentStatus.SUCCESS
              and p.bookingConfirmed = false
              and p.updatedAt < :before
            order by p.updatedAt
            """)
    List<Payment> findUnconfirmed(@Param("before") Instant before, Limit limit);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Payment p
            set p.bookingConfirmed = true,
                p.updatedAt = :now,
                p.version = p.version + 1
            where p.id = :id
              and p.status = uz.devlopers.payment.entity.PaymentStatus.SUCCESS
              and p.bookingConfirmed = false
            """)
    int markBookingConfirmed(@Param("id") Long id, @Param("now") Instant now);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Payment p
            set p.status = uz.devlopers.payment.entity.PaymentStatus.REFUNDED,
                p.failureReason = :reason,
                p.updatedAt = :now,
                p.version = p.version + 1
            where p.id = :id
              and p.status = uz.devlopers.payment.entity.PaymentStatus.SUCCESS
              and p.bookingConfirmed = false
            """)
    int markRefunded(@Param("id") Long id, @Param("reason") String reason, @Param("now") Instant now);

    /** Moves a payment to the end of the retry queue after a failed attempt (round-robin retries). */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Payment p
            set p.updatedAt = :now
            where p.id = :id
              and p.status = uz.devlopers.payment.entity.PaymentStatus.SUCCESS
              and p.bookingConfirmed = false
            """)
    int markRetryAttempt(@Param("id") Long id, @Param("now") Instant now);
}
