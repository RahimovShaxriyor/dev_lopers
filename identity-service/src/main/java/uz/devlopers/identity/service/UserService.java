package uz.devlopers.identity.service;

import java.time.Clock;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.devlopers.common.exception.ApiException;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.NotFoundException;
import uz.devlopers.common.security.CurrentUser;
import uz.devlopers.identity.audit.AuditService;
import uz.devlopers.identity.dto.UserResponse;
import uz.devlopers.identity.entity.AuditAction;
import uz.devlopers.identity.entity.Role;
import uz.devlopers.identity.entity.User;
import uz.devlopers.identity.entity.UserStatus;
import uz.devlopers.identity.repository.UserRepository;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final UserMapper userMapper;
    private final RefreshTokenService refreshTokenService;
    private final AuditService auditService;
    private final Clock clock;

    public UserService(UserRepository userRepository, UserMapper userMapper, RefreshTokenService refreshTokenService,
                       AuditService auditService, Clock clock) {
        this.userRepository = userRepository;
        this.userMapper = userMapper;
        this.refreshTokenService = refreshTokenService;
        this.auditService = auditService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public UserResponse me(CurrentUser currentUser) {
        return userMapper.toResponse(find(currentUser.id()));
    }

    /**
     * Replaces the roles of a user (ADMIN only, checked by the security rules). USER is always kept.
     * An admin cannot remove ADMIN from themselves, so the system is never left without an admin by mistake.
     * New roles are in the user's tokens after the next refresh or login. When a role is taken away, every refresh
     * token family of the user is revoked: the user logs in again and cannot keep the old role by refreshing.
     * The access token already issued keeps the old roles until it expires (at most 15 minutes, ADR 0012).
     */
    @Transactional
    public UserResponse updateRoles(UUID userId, Set<Role> roles, CurrentUser admin) {
        EnumSet<Role> newRoles = EnumSet.copyOf(roles);
        newRoles.add(Role.USER);
        if (userId.toString().equals(admin.id()) && !newRoles.contains(Role.ADMIN)) {
            throw new ConflictException("CANNOT_REMOVE_OWN_ADMIN", "An administrator cannot remove their own ADMIN role");
        }
        if (!newRoles.contains(Role.ADMIN)) {
            userRepository.lockAdminChanges();
        }
        checkActorIsActiveAdmin(admin);
        User user = find(userId.toString());
        EnumSet<Role> oldRoles = EnumSet.copyOf(user.getRoles());
        if (oldRoles.contains(Role.ADMIN) && !newRoles.contains(Role.ADMIN)) {
            checkNotLastAdmin(user);
        }
        if (oldRoles.equals(newRoles)) {
            return userMapper.toResponse(user);
        }
        user.setRoles(newRoles);
        user.setUpdatedAt(clock.instant());
        UserResponse saved = userMapper.toResponse(userRepository.saveAndFlush(user));
        boolean downgrade = !newRoles.containsAll(oldRoles);
        int revoked = downgrade ? refreshTokenService.revokeAllOfUser(userId) : 0;
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("from", oldRoles.stream().map(Enum::name).toList());
        details.put("to", newRoles.stream().map(Enum::name).toList());
        details.put("revokedTokens", revoked);
        auditService.record(actorId(admin), AuditAction.ROLES_CHANGED, userId, details);
        return saved;
    }

    /**
     * Blocks a user (ADMIN only): login and refresh are refused and every refresh token family is revoked at once.
     * An access token already issued stays valid until it expires (at most 15 minutes): the services check tokens
     * locally, without asking identity-service (ADR 0012). An admin cannot block themselves, nor the last active
     * administrator. Blocking twice is a no-op.
     */
    @Transactional
    public UserResponse block(UUID userId, CurrentUser admin) {
        if (userId.toString().equals(admin.id())) {
            throw new ConflictException("CANNOT_BLOCK_SELF", "An administrator cannot block themselves");
        }
        userRepository.lockAdminChanges();
        checkActorIsActiveAdmin(admin);
        User user = find(userId.toString());
        if (user.getStatus() == UserStatus.BLOCKED) {
            return userMapper.toResponse(user);
        }
        if (user.getRoles().contains(Role.ADMIN)) {
            checkNotLastAdmin(user);
        }
        user.setStatus(UserStatus.BLOCKED);
        user.setUpdatedAt(clock.instant());
        UserResponse saved = userMapper.toResponse(userRepository.saveAndFlush(user));
        int revoked = refreshTokenService.revokeAllOfUser(userId);
        auditService.record(actorId(admin), AuditAction.USER_BLOCKED, userId, Map.of("revokedTokens", revoked));
        return saved;
    }

    /** Unblocks a user (ADMIN only). The user logs in again; unblocking an active user is a no-op. */
    @Transactional
    public UserResponse unblock(UUID userId, CurrentUser admin) {
        checkActorIsActiveAdmin(admin);
        User user = find(userId.toString());
        if (user.getStatus() == UserStatus.ACTIVE) {
            return userMapper.toResponse(user);
        }
        user.setStatus(UserStatus.ACTIVE);
        user.setUpdatedAt(clock.instant());
        UserResponse saved = userMapper.toResponse(userRepository.saveAndFlush(user));
        auditService.record(actorId(admin), AuditAction.USER_UNBLOCKED, userId, Map.of());
        return saved;
    }

    /**
     * An admin blocked or demoted a moment ago still has a valid access token (with ADMIN) for up to 15 minutes:
     * it must not be able to change roles or block others with it. The database decides, not the token.
     */
    private void checkActorIsActiveAdmin(CurrentUser actor) {
        User user = parseUuid(actor.id()).flatMap(userRepository::findById)
                .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                        "Not enough permissions for this operation"));
        if (user.getStatus() == UserStatus.BLOCKED) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_BLOCKED", "This account is blocked");
        }
        if (!user.getRoles().contains(Role.ADMIN)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Not enough permissions for this operation");
        }
    }

    /** Called under {@link UserRepository#lockAdminChanges()}. */
    private void checkNotLastAdmin(User admin) {
        if (admin.getStatus() == UserStatus.ACTIVE && userRepository.countOtherActiveAdmins(admin.getId()) == 0) {
            throw new ConflictException("LAST_ADMIN", "The last active administrator cannot be blocked or lose ADMIN");
        }
    }

    private User find(String id) {
        return parseUuid(id).flatMap(userRepository::findById)
                .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "User " + id + " not found"));
    }

    private static UUID actorId(CurrentUser actor) {
        return parseUuid(actor.id()).orElse(null);
    }

    /** Service tokens have "service:..." as subject, which is not a user id. */
    private static Optional<UUID> parseUuid(String id) {
        try {
            return Optional.of(UUID.fromString(id));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
