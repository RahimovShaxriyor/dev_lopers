package uz.devlopers.booking.repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import uz.devlopers.booking.entity.Booking;

/**
 * Every status change is one conditional UPDATE. The WHERE clause is the business rule,
 * and "0 rows updated" means the rule did not hold (another request changed the booking first).
 */
public interface BookingRepository extends JpaRepository<Booking, Long> {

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

    /** Cancel is possible only while PENDING and before a payment was attached. */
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
