package uz.devlopers.identity.service;

import java.util.EnumSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.identity.config.IdentityProperties;
import uz.devlopers.identity.entity.Role;
import uz.devlopers.identity.repository.UserRepository;

/**
 * Creates the first administrator from IDENTITY_ADMIN_EMAIL / IDENTITY_ADMIN_PASSWORD if that user
 * does not exist yet. An existing user is never changed (the password is not reset on restart).
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final IdentityProperties properties;
    private final UserRepository userRepository;
    private final AuthService authService;

    public AdminBootstrap(IdentityProperties properties, UserRepository userRepository, AuthService authService) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.authService = authService;
    }

    @Override
    public void run(ApplicationArguments args) {
        IdentityProperties.Admin admin = properties.admin();
        if (admin.email().isBlank() || admin.password().isBlank()) {
            log.info("No initial administrator configured (IDENTITY_ADMIN_EMAIL / IDENTITY_ADMIN_PASSWORD)");
            return;
        }
        if (userRepository.existsByEmail(AuthService.normalizeEmail(admin.email()))) {
            return;
        }
        try {
            authService.createUser(admin.email(), admin.password(), EnumSet.of(Role.USER, Role.ADMIN));
            log.info("Initial administrator created");
        } catch (ConflictException e) {
            // another instance created it at the same moment
            log.info("Initial administrator already exists");
        }
    }
}
