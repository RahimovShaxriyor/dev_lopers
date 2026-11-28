package uz.devlopers.identity.entity;

/** Actions written to the audit log. The name is stored as text (column audit_log.action). */
public enum AuditAction {
    ADMIN_BOOTSTRAP,
    ROLES_CHANGED,
    USER_BLOCKED,
    USER_UNBLOCKED,
    PASSWORD_CHANGED,
    REFRESH_TOKEN_REUSE
}
