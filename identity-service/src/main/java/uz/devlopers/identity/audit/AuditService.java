package uz.devlopers.identity.audit;

import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.devlopers.identity.dto.AuditEntryResponse;
import uz.devlopers.identity.dto.PageResponse;
import uz.devlopers.identity.entity.AuditAction;
import uz.devlopers.identity.entity.AuditLogEntry;
import uz.devlopers.identity.repository.AuditLogRepository;

/**
 * Writes the audit log. {@link #record} joins the caller's transaction: the entry is saved together with the
 * change it describes (a role change that rolls back leaves no entry, and the other way round).
 */
@Service
public class AuditService {

    public static final String TARGET_USER = "USER";

    private final AuditLogRepository repository;
    private final Clock clock;

    public AuditService(AuditLogRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** @param actorId who did it, null = the system */
    @Transactional
    public void record(UUID actorId, AuditAction action, UUID targetUserId, Map<String, Object> details) {
        repository.save(new AuditLogEntry(actorId, action.name(), TARGET_USER,
                targetUserId == null ? null : targetUserId.toString(), details == null ? Map.of() : details,
                ClientIp.current(), clock.instant()));
    }

    /** Newest first, optionally only one actor and/or one action (ADMIN only, see SecurityConfig). */
    @Transactional(readOnly = true)
    public PageResponse<AuditEntryResponse> search(Optional<UUID> actorId, Optional<AuditAction> action,
                                                   int page, int size) {
        return PageResponse.of(
                repository.search(actorId.orElse(null), action.map(Enum::name).orElse(null), PageRequest.of(page, size)),
                entry -> new AuditEntryResponse(entry.getId(), entry.getActorId(), entry.getAction(),
                        entry.getTargetType(), entry.getTargetId(), entry.getDetails(), entry.getIp(),
                        entry.getCreatedAt()));
    }
}
