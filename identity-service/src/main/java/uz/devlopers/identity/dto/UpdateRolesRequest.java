package uz.devlopers.identity.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.Set;
import uz.devlopers.identity.entity.Role;

/** The full new set of roles. USER is always kept, even if it is not in the list. */
public record UpdateRolesRequest(@NotEmpty Set<@NotNull Role> roles) {
}
