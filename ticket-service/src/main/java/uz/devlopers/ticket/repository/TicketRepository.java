package uz.devlopers.ticket.repository;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import uz.devlopers.ticket.entity.Ticket;

public interface TicketRepository extends JpaRepository<Ticket, UUID> {

    Optional<Ticket> findByBookingId(Long bookingId);

    Optional<Ticket> findByQrToken(String qrToken);
}
