package uz.devlopers.identity.dto;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import uz.devlopers.identity.entity.Role;
import uz.devlopers.identity.entity.UserStatus;

/** {@code mustChangePassword}: the user must change the password before using the API (first administrator). */
public record UserResponse(UUID id, String email, Set<Role> roles, UserStatus status, boolean mustChangePassword,
                           Instant createdAt) {
}
