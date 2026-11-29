package uz.devlopers.seat.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import uz.devlopers.seat.entity.Seat;

/**
 * Seat status changes are done with single atomic UPDATE statements.
 * PostgreSQL locks the row during UPDATE, so when two transactions try to hold the
 * same seat, the second one re-checks the WHERE condition after the first commits
 * and updates 0 rows. "0 rows updated" means "someone else was faster".
 */
public interface SeatRepository extends JpaRepository<Seat, Long> {

    List<Seat> findByEventIdOrderByRowLabelAscSeatNumberAsc(Long eventId, Limit limit);

    long countByEventId(Long eventId);

    /** One row per event and currency of the seats: prices and counts in one GROUP BY (see {@link SeatSummaryRow}). */
    @Query("""
            select s.eventId as eventId, s.currency as currency,
                   min(s.priceMinor) as minPriceMinor, max(s.priceMinor) as maxPriceMinor,
                   min(case when s.status = uz.devlopers.seat.entity.SeatStatus.AVAILABLE
                                 or (s.status = uz.devlopers.seat.entity.SeatStatus.HELD and s.heldUntil < :expiredBefore)
                            then s.priceMinor end) as minAvailablePriceMinor,
                   count(s) as totalSeats,
                   sum(case when s.status = uz.devlopers.seat.entity.SeatStatus.AVAILABLE
                                 or (s.status = uz.devlopers.seat.entity.SeatStatus.HELD and s.heldUntil < :expiredBefore)
                            then 1 else 0 end) as availableSeats
            from Seat s
            where s.eventId in :eventIds
            group by s.eventId, s.currency
            """)
    List<SeatSummaryRow> summarize(@Param("eventIds") Collection<Long> eventIds,
                                   @Param("expiredBefore") Instant expiredBefore);

    /** A row of {@link #summarize}. */
    interface SeatSummaryRow {
        Long getEventId();

        String getCurrency();

        Long getMinPriceMinor();

        Long getMaxPriceMinor();

        Long getMinAvailablePriceMinor();

        Long getTotalSeats();

        Long getAvailableSeats();
    }

    @Query("""
            select s from Seat s
            where s.eventId = :eventId
              and (s.status = uz.devlopers.seat.entity.SeatStatus.AVAILABLE
                   or (s.status = uz.devlopers.seat.entity.SeatStatus.HELD and s.heldUntil < :expiredBefore))
            order by s.rowLabel, s.seatNumber
            """)
    List<Seat> findAvailable(@Param("eventId") Long eventId, @Param("expiredBefore") Instant expiredBefore,
                             Limit limit);

    /**
     * Holds the seat if it is free, its old hold expired before {@code expiredBefore} (deadline + grace),
     * or it is already held with the same token (so a retried request is safe).
     * Returns the number of updated rows: 1 = success, 0 = not available.
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Seat s
            set s.status = uz.devlopers.seat.entity.SeatStatus.HELD,
                s.holdToken = :token,
                s.heldUntil = :heldUntil,
                s.updatedAt = :now,
                s.version = s.version + 1
            where s.id = :seatId
              and (s.status = uz.devlopers.seat.entity.SeatStatus.AVAILABLE
                   or (s.status = uz.devlopers.seat.entity.SeatStatus.HELD
                       and (s.heldUntil < :expiredBefore or s.holdToken = :token)))
            """)
    int hold(@Param("seatId") Long seatId, @Param("token") UUID token, @Param("heldUntil") Instant heldUntil,
             @Param("expiredBefore") Instant expiredBefore, @Param("now") Instant now);

    /**
     * Moves the deadline of a hold that this token still owns (not expired beyond the grace period).
     * Unlike {@link #hold}, it never takes a seat that was freed or given to someone else.
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Seat s
            set s.heldUntil = :heldUntil,
                s.updatedAt = :now,
                s.version = s.version + 1
            where s.id = :seatId
              and s.holdToken = :token
              and s.status = uz.devlopers.seat.entity.SeatStatus.HELD
              and s.heldUntil >= :expiredBefore
            """)
    int extendHold(@Param("seatId") Long seatId, @Param("token") UUID token, @Param("heldUntil") Instant heldUntil,
                   @Param("expiredBefore") Instant expiredBefore, @Param("now") Instant now);

    /** Marks a held seat as sold. Only the holder (same token) can do it. Retrying is safe. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Seat s
            set s.status = uz.devlopers.seat.entity.SeatStatus.SOLD,
                s.heldUntil = null,
                s.updatedAt = :now,
                s.version = s.version + 1
            where s.id = :seatId
              and s.holdToken = :token
              and s.status in (uz.devlopers.seat.entity.SeatStatus.HELD, uz.devlopers.seat.entity.SeatStatus.SOLD)
            """)
    int sell(@Param("seatId") Long seatId, @Param("token") UUID token, @Param("now") Instant now);

    /** Releases a held seat. Only the holder (same token) can do it. A sold seat is never released. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Seat s
            set s.status = uz.devlopers.seat.entity.SeatStatus.AVAILABLE,
                s.holdToken = null,
                s.heldUntil = null,
                s.updatedAt = :now,
                s.version = s.version + 1
            where s.id = :seatId
              and s.holdToken = :token
              and s.status = uz.devlopers.seat.entity.SeatStatus.HELD
            """)
    int release(@Param("seatId") Long seatId, @Param("token") UUID token, @Param("now") Instant now);

    /**
     * A sold seat goes back on sale after a refund (the booking was refunded or its event cancelled). Only the
     * buyer's token can do it; repeating it does nothing. Whether the seat can be booked again is decided by
     * {@link #hold} (it checks the event), so the seats of a cancelled event stay unsellable.
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Seat s
            set s.status = uz.devlopers.seat.entity.SeatStatus.AVAILABLE,
                s.holdToken = null,
                s.heldUntil = null,
                s.updatedAt = :now,
                s.version = s.version + 1
            where s.id = :seatId
              and s.holdToken = :token
              and s.status = uz.devlopers.seat.entity.SeatStatus.SOLD
            """)
    int returnSold(@Param("seatId") Long seatId, @Param("token") UUID token, @Param("now") Instant now);

    /** Background cleanup: returns holds that expired before {@code expiredBefore} to AVAILABLE. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Seat s
            set s.status = uz.devlopers.seat.entity.SeatStatus.AVAILABLE,
                s.holdToken = null,
                s.heldUntil = null,
                s.updatedAt = :now,
                s.version = s.version + 1
            where s.status = uz.devlopers.seat.entity.SeatStatus.HELD
              and s.heldUntil < :expiredBefore
            """)
    int releaseExpiredHolds(@Param("expiredBefore") Instant expiredBefore, @Param("now") Instant now);
}
