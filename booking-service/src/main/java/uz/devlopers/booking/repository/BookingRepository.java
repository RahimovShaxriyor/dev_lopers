package uz.devlopers.booking.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import uz.devlopers.booking.entity.Booking;
import uz.devlopers.booking.entity.RefundReason;

/**
 * Every status change is one conditional UPDATE. The WHERE clause is the business rule,
 * and "0 rows updated" means the rule did not hold (another request changed the booking first).
 */
public interface BookingRepository extends JpaRepository<Booking, Long> {

    Page<Booking> findByUserId(String userId, Pageable pageable);

    /**
     * Serializes the bookings of one user for one event until the end of the current transaction
     * (a PostgreSQL advisory lock on the hash of {@code key}), so two parallel requests cannot both pass the
     * limit check. A hash collision of two different keys only makes them wait for each other.
     */
    @Query(value = "select count(*) from (select pg_advisory_xact_lock(hashtextextended(:key, 0))) locked",
            nativeQuery = true)
    long lockUserEvent(@Param("key") String key);

    /** Unpaid bookings of a user for an event that still hold a seat (not expired, or being paid). */
    @Query("""
            select count(b) from Booking b
            where b.userId = :userId
              and b.eventId = :eventId
              and b.status = uz.devlopers.booking.entity.BookingStatus.PENDING
              and (b.paymentId is not null or b.expiresAt > :now)
            """)
    long countActivePending(@Param("userId") String userId, @Param("eventId") Long eventId, @Param("now") Instant now);

    /**
     * Bookings of cancelled events that still have to be closed: unpaid ones without a payment in progress
     * (cancelled) and paid ones (refunded). A booking whose payment is in progress is left to the payment: the seat
     * can no longer be sold, so the charge is refunded, or the payment fails and the booking is picked up next time.
     */
    @Query("""
            select b from Booking b
            where b.eventId in :eventIds
              and ((b.status = uz.devlopers.booking.entity.BookingStatus.PENDING and b.paymentId is null)
                   or b.status = uz.devlopers.booking.entity.BookingStatus.CONFIRMED)
            order by b.id
            """)
    List<Booking> findOpenOfEvents(@Param("eventIds") Collection<Long> eventIds, Limit limit);

    /** Refunds whose next attempt is due. */
    @Query("""
            select b from Booking b
            where b.status = uz.devlopers.booking.entity.BookingStatus.REFUNDING
              and b.refundNextRetryAt <= :now
            order by b.refundNextRetryAt
            """)
    List<Booking> findRefundsDue(@Param("now") Instant now, Limit limit);

    /**
     * CONFIRMED -> REFUNDING. The steps are due at {@code nextRetryAt} in case the request doing them dies first.
     * Only one of parallel requests (user, event cancellation job) wins.
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Booking b
            set b.status = uz.devlopers.booking.entity.BookingStatus.REFUNDING,
                b.refundReason = :reason,
                b.refundRetryCount = 0,
                b.refundNextRetryAt = :nextRetryAt,
                b.updatedAt = :now,
                b.version = b.version + 1
            where b.id = :id
              and b.status = uz.devlopers.booking.entity.BookingStatus.CONFIRMED
            """)
    int startRefund(@Param("id") Long id, @Param("reason") RefundReason reason,
                    @Param("nextRetryAt") Instant nextRetryAt, @Param("now") Instant now);

    /** All refund steps are done. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Booking b
            set b.status = uz.devlopers.booking.entity.BookingStatus.REFUNDED,
                b.refundRetryCount = 0,
                b.refundNextRetryAt = null,
                b.updatedAt = :now,
                b.version = b.version + 1
            where b.id = :id
              and b.status = uz.devlopers.booking.entity.BookingStatus.REFUNDING
            """)
    int markRefunded(@Param("id") Long id, @Param("now") Instant now);

    /**
     * A refund the user asked for turned out impossible (the ticket was already used at the entrance):
     * REFUNDING -> CONFIRMED. Never for a cancelled event: that money goes back anyway.
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Booking b
            set b.status = uz.devlopers.booking.entity.BookingStatus.CONFIRMED,
                b.refundReason = null,
                b.refundRetryCount = 0,
                b.refundNextRetryAt = null,
                b.updatedAt = :now,
                b.version = b.version + 1
            where b.id = :id
              and b.status = uz.devlopers.booking.entity.BookingStatus.REFUNDING
              and b.refundReason = uz.devlopers.booking.entity.RefundReason.USER_REQUEST
            """)
    int abortRefund(@Param("id") Long id, @Param("now") Instant now);

    /** Plans the next attempt of the refund steps. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Booking b
            set b.refundRetryCount = :retryCount,
                b.refundNextRetryAt = :nextRetryAt,
                b.updatedAt = :now,
                b.version = b.version + 1
            where b.id = :id
              and b.status = uz.devlopers.booking.entity.BookingStatus.REFUNDING
            """)
    int scheduleRefundRetry(@Param("id") Long id, @Param("retryCount") int retryCount,
                            @Param("nextRetryAt") Instant nextRetryAt, @Param("now") Instant now);

    /**
     * The seat could not be sold because the event was cancelled while the payment was running: the booking is
     * cancelled and payment-service refunds the charge.
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Booking b
            set b.status = uz.devlopers.booking.entity.BookingStatus.CANCELLED,
                b.updatedAt = :now,
                b.version = b.version + 1
            where b.id = :id
              and b.status = uz.devlopers.booking.entity.BookingStatus.PENDING
              and b.paymentId = :paymentId
            """)
    int cancelForClosedEvent(@Param("id") Long id, @Param("paymentId") Long paymentId, @Param("now") Instant now);

    @Query("""
            select b from Booking b
            where b.status = uz.devlopers.booking.entity.BookingStatus.PENDING
              and b.paymentId is null
              and b.expiresAt < :threshold
            order by b.expiresAt
            """)
    List<Booking> findExpiredPending(@Param("threshold") Instant threshold, Limit limit);

    /**
     * Before a new booking for a seat is saved: older PENDING bookings of that seat whose time
     * is over become EXPIRED (seat-service already gave the seat to the new booking).
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Booking b
            set b.status = uz.devlopers.booking.entity.BookingStatus.EXPIRED,
                b.updatedAt = :now,
                b.version = b.version + 1
            where b.seatId = :seatId
              and b.status = uz.devlopers.booking.entity.BookingStatus.PENDING
              and b.paymentId is null
              and b.expiresAt < :now
            """)
    int expireStaleForSeat(@Param("seatId") Long seatId, @Param("now") Instant now);

    /**
     * Payment-service is about to charge: bind the payment (from now on cancel and the expiry job leave the
     * booking alone) and move the deadline to {@code expiresAt}. Only a booking that is not expired by our clock.
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Booking b
            set b.paymentId = :paymentId,
                b.expiresAt = :expiresAt,
                b.updatedAt = :now,
                b.version = b.version + 1
            where b.id = :id
              and b.status = uz.devlopers.booking.entity.BookingStatus.PENDING
              and b.paymentId is null
              and b.expiresAt > :now
            """)
    int startPayment(@Param("id") Long id, @Param("paymentId") Long paymentId,
                     @Param("expiresAt") Instant expiresAt, @Param("now") Instant now);

    /** The payment failed before any money was taken: the booking can be paid again (or expire, or be cancelled). */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Booking b
            set b.paymentId = null,
                b.updatedAt = :now,
                b.version = b.version + 1
            where b.id = :id
              and b.status = uz.devlopers.booking.entity.BookingStatus.PENDING
              and b.paymentId = :paymentId
            """)
    int releasePayment(@Param("id") Long id, @Param("paymentId") Long paymentId, @Param("now") Instant now);

    /** The seat hold was lost before a payment started (seat-service no longer knows our token). */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Booking b
            set b.status = uz.devlopers.booking.entity.BookingStatus.EXPIRED,
                b.updatedAt = :now,
                b.version = b.version + 1
            where b.id = :id
              and b.status = uz.devlopers.booking.entity.BookingStatus.PENDING
              and b.paymentId is null
            """)
    int expireAfterLostHold(@Param("id") Long id, @Param("now") Instant now);

    /**
     * Payment-service starts confirmation: attach the payment so that the booking can no longer be
     * cancelled or expired. Allowed once (before expiry + grace) or again with the same payment (retry).
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Booking b
            set b.paymentId = :paymentId,
                b.updatedAt = :now,
                b.version = b.version + 1
            where b.id = :id
              and b.status = uz.devlopers.booking.entity.BookingStatus.PENDING
              and ((b.paymentId is null and b.expiresAt > :notExpiredAfter) or b.paymentId = :paymentId)
            """)
    int attachPayment(@Param("id") Long id, @Param("paymentId") Long paymentId,
                      @Param("notExpiredAfter") Instant notExpiredAfter, @Param("now") Instant now);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Booking b
            set b.status = uz.devlopers.booking.entity.BookingStatus.CONFIRMED,
                b.ticketId = :ticketId,
                b.updatedAt = :now,
                b.version = b.version + 1
            where b.id = :id
              and b.status = uz.devlopers.booking.entity.BookingStatus.PENDING
              and b.paymentId = :paymentId
            """)
    int markConfirmed(@Param("id") Long id, @Param("paymentId") Long paymentId,
                      @Param("ticketId") UUID ticketId, @Param("now") Instant now);

    /** The seat was lost while payment was in progress (hold expired and was taken). */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Booking b
            set b.status = uz.devlopers.booking.entity.BookingStatus.EXPIRED,
                b.updatedAt = :now,
                b.version = b.version + 1
            where b.id = :id
              and b.status = uz.devlopers.booking.entity.BookingStatus.PENDING
              and b.paymentId = :paymentId
            """)
    int expireAfterLostSeat(@Param("id") Long id, @Param("paymentId") Long paymentId, @Param("now") Instant now);

    /**
     * Cancel is possible only while PENDING and before a payment was attached (by the user, or because the event was
     * cancelled).
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Booking b
            set b.status = uz.devlopers.booking.entity.BookingStatus.CANCELLED,
                b.updatedAt = :now,
                b.version = b.version + 1
            where b.id = :id
              and b.status = uz.devlopers.booking.entity.BookingStatus.PENDING
              and b.paymentId is null
            """)
    int cancel(@Param("id") Long id, @Param("now") Instant now);

    /** Used by the expiry job; same rule as cancel, but only after the time is over. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Booking b
            set b.status = uz.devlopers.booking.entity.BookingStatus.EXPIRED,
                b.updatedAt = :now,
                b.version = b.version + 1
            where b.id = :id
              and b.status = uz.devlopers.booking.entity.BookingStatus.PENDING
              and b.paymentId is null
              and b.expiresAt < :threshold
            """)
    int expire(@Param("id") Long id, @Param("threshold") Instant threshold, @Param("now") Instant now);
}
