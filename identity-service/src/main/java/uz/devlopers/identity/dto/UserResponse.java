package uz.devlopers.identity.dto;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import uz.devlopers.identity.entity.Role;

public record UserResponse(UUID id, String email, Set<Role> roles, Instant createdAt) {
}
