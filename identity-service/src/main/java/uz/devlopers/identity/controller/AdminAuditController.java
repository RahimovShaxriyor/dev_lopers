package uz.devlopers.identity.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.Optional;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.devlopers.identity.audit.AuditService;
import uz.devlopers.identity.dto.AuditEntryResponse;
import uz.devlopers.identity.dto.PageResponse;
import uz.devlopers.identity.entity.AuditAction;

/** Admin API (gateway: /api/admin/audit). ADMIN only (see SecurityConfig). */
@Tag(name = "Admin", description = "Audit log of security-relevant actions")
@RestController
@RequestMapping("/api/admin/audit")
public class AdminAuditController {

    private final AuditService auditService;

    public AdminAuditController(AuditService auditService) {
        this.auditService = auditService;
    }

    /** Newest first. {@code actor} = user id of who did it, {@code action} = e.g. ROLES_CHANGED. */
    @GetMapping
    public PageResponse<AuditEntryResponse> list(@RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page,
                                                 @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
                                                 @RequestParam(required = false) UUID actor,
                                                 @RequestParam(required = false) AuditAction action) {
        return auditService.search(Optional.ofNullable(actor), Optional.ofNullable(action), page, size);
    }
}
