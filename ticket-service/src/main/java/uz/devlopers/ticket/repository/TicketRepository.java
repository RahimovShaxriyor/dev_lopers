package uz.devlopers.ticket.repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import uz.devlopers.ticket.entity.Ticket;

public interface TicketRepository extends JpaRepository<Ticket, UUID> {

    Optional<Ticket> findByBookingId(Long bookingId);

    Optional<Ticket> findByQrTokenHash(String qrTokenHash);

    Page<Ticket> findByUserId(String userId, Pageable pageable);

    /**
     * VALID -> CANCELLED (the booking was refunded or its event cancelled). From now on its QR answers
     * TICKET_CANCELLED. A ticket already used at the entrance is not changed.
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Ticket t
            set t.status = uz.devlopers.ticket.entity.TicketStatus.CANCELLED,
                t.version = t.version + 1
            where t.id = :id
              and t.bookingId = :bookingId
              and t.status = uz.devlopers.ticket.entity.TicketStatus.VALID
            """)
    int cancel(@Param("id") UUID id, @Param("bookingId") Long bookingId);

    /**
     * Marks the ticket as used if it is still VALID and belongs to this event. A single conditional
     * UPDATE, so two scanners checking the same QR at the same moment cannot both let it in.
     * Returns the number of updated rows: 1 = let in, 0 = refused (the caller re-reads to say why).
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Ticket t
            set t.status = uz.devlopers.ticket.entity.TicketStatus.USED,
                t.usedAt = :now,
                t.usedBy = :staffId,
                t.version = t.version + 1
            where t.qrTokenHash = :hash
              and t.eventId = :eventId
              and t.status = uz.devlopers.ticket.entity.TicketStatus.VALID
            """)
    int markUsed(@Param("hash") String hash, @Param("eventId") Long eventId,
                 @Param("staffId") String staffId, @Param("now") Instant now);
}
