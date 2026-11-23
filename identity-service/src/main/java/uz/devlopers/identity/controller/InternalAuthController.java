package uz.devlopers.identity.controller;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uz.devlopers.identity.dto.ServiceTokenRequest;
import uz.devlopers.identity.dto.TokenResponse;
import uz.devlopers.identity.service.AuthService;

/** Service tokens for our own microservices (client credentials). Not routed by the gateway. */
@Hidden
@RestController
@RequestMapping("/internal/auth")
public class InternalAuthController {

    private final AuthService authService;

    public InternalAuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/token")
    public TokenResponse token(@Valid @RequestBody ServiceTokenRequest request) {
        return authService.serviceToken(request.clientId(), request.clientSecret());
    }
}
