package uz.devlopers.identity.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uz.devlopers.common.security.CurrentUser;
import uz.devlopers.identity.dto.UpdateRolesRequest;
import uz.devlopers.identity.dto.UserResponse;
import uz.devlopers.identity.service.UserService;

/** Public API (gateway: /api/users/**). */
@Tag(name = "Users", description = "Current user, roles and blocking")
@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/me")
    public UserResponse me(CurrentUser user) {
        return userService.me(user);
    }

    /** ADMIN only (see SecurityConfig). */
    @PutMapping("/{id}/roles")
    public UserResponse updateRoles(@PathVariable UUID id, @Valid @RequestBody UpdateRolesRequest request,
                                    CurrentUser admin) {
        return userService.updateRoles(id, request.roles(), admin);
    }

    /** ADMIN only. Refuses login/refresh (ACCOUNT_BLOCKED) and ends every session; 409 CANNOT_BLOCK_SELF. */
    @PostMapping("/{id}/block")
    public UserResponse block(@PathVariable UUID id, CurrentUser admin) {
        return userService.block(id, admin);
    }

    /** ADMIN only. */
    @PostMapping("/{id}/unblock")
    public UserResponse unblock(@PathVariable UUID id, CurrentUser admin) {
        return userService.unblock(id, admin);
    }
}
