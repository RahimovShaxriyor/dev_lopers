package uz.devlopers.identity.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** One audit log entry. {@code actorId} null = done by the system. */
public record AuditEntryResponse(Long id, UUID actorId, String action, String targetType, String targetId,
                                 Map<String, Object> details, String ip, Instant createdAt) {
}
