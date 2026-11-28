package uz.devlopers.identity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChangePasswordRequest(
        @NotBlank @Size(max = 72) String currentPassword,
        // no minimum here: PasswordPolicy answers PASSWORD_TOO_SHORT, the code the clients know
        @NotBlank @Size(max = 72) String newPassword) {
}
