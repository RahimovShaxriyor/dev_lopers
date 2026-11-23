package uz.devlopers.identity.service;

import java.time.Clock;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.NotFoundException;
import uz.devlopers.common.security.CurrentUser;
import uz.devlopers.identity.dto.UserResponse;
import uz.devlopers.identity.entity.Role;
import uz.devlopers.identity.entity.User;
import uz.devlopers.identity.repository.UserRepository;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final UserMapper userMapper;
    private final Clock clock;

    public UserService(UserRepository userRepository, UserMapper userMapper, Clock clock) {
        this.userRepository = userRepository;
        this.userMapper = userMapper;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public UserResponse me(CurrentUser currentUser) {
        return userMapper.toResponse(find(currentUser.id()));
    }

    /**
     * Replaces the roles of a user (ADMIN only, checked by the security rules). USER is always kept.
     * An admin cannot remove ADMIN from themselves, so the system is never left without an admin by mistake.
     * The new roles are in the user's tokens after the next refresh or login (at most 15 minutes).
     */
    @Transactional
    public UserResponse updateRoles(UUID userId, Set<Role> roles, CurrentUser admin) {
        User user = find(userId.toString());
        EnumSet<Role> newRoles = EnumSet.copyOf(roles);
        newRoles.add(Role.USER);
        if (userId.toString().equals(admin.id()) && !newRoles.contains(Role.ADMIN)) {
            throw new ConflictException("CANNOT_REMOVE_OWN_ADMIN", "An administrator cannot remove their own ADMIN role");
        }
        user.setRoles(newRoles);
        user.setUpdatedAt(clock.instant());
        return userMapper.toResponse(userRepository.saveAndFlush(user));
    }

    private User find(String id) {
        return parseUuid(id).flatMap(userRepository::findById)
                .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "User " + id + " not found"));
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
