package uz.devlopers.identity.repository;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import uz.devlopers.identity.entity.AuditLogEntry;

public interface AuditLogRepository extends JpaRepository<AuditLogEntry, Long> {

    /** Newest first; a null filter matches everything. */
    @Query("""
            select a from AuditLogEntry a
            where (:actorId is null or a.actorId = :actorId) and (:action is null or a.action = :action)
            order by a.createdAt desc, a.id desc
            """)
    Page<AuditLogEntry> search(UUID actorId, String action, Pageable pageable);
}
