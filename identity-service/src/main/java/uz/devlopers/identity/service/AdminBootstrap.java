package uz.devlopers.identity.service;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import uz.devlopers.common.config.InsecureConfigurationException;
import uz.devlopers.common.config.SecretChecks;
import uz.devlopers.common.exception.ApiException;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.identity.audit.AuditService;
import uz.devlopers.identity.config.IdentityProperties;
import uz.devlopers.identity.entity.AuditAction;
import uz.devlopers.identity.entity.Role;
import uz.devlopers.identity.entity.User;
import uz.devlopers.identity.repository.UserRepository;

/**
 * Creates the first administrator from IDENTITY_ADMIN_EMAIL / IDENTITY_ADMIN_PASSWORD if that user
 * does not exist yet. An existing user is never changed (the password is not reset on restart).
 * <ul>
 *   <li>Before the administrator is created, the password from .env is checked: it must pass the password policy
 *       (8+ characters, not a common password) and must not be the placeholder from .env.example. Otherwise the service
 *       does not start. An administrator that already exists is left alone (its password is not the .env one any more).</li>
 *   <li>The created administrator must change that password before using the API ({@code must_change_password}).</li>
 * </ul>
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final IdentityProperties properties;
    private final UserRepository userRepository;
    private final AuthService authService;
    private final AuditService auditService;
    private final PasswordPolicy passwordPolicy;

    public AdminBootstrap(IdentityProperties properties, UserRepository userRepository, AuthService authService,
                          AuditService auditService, PasswordPolicy passwordPolicy) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.authService = authService;
        this.auditService = auditService;
        this.passwordPolicy = passwordPolicy;
    }

    static void checkConfiguredPassword(IdentityProperties.Admin admin, PasswordPolicy passwordPolicy) {
        if (admin.email().isBlank() || admin.password().isBlank()) {
            return;
        }
        if (SecretChecks.isPlaceholder(admin.password())) {
            throw new InsecureConfigurationException(
                    "identity.admin.password (IDENTITY_ADMIN_PASSWORD) still has the placeholder value from .env.example",
                    "Set a long random password in .env, e.g. openssl rand -hex 24.");
        }
        try {
            passwordPolicy.check(admin.password());
        } catch (ApiException e) {
            throw new InsecureConfigurationException("identity.admin.password (IDENTITY_ADMIN_PASSWORD) is refused by the "
                    + "password policy: " + e.getCode() + " (" + e.getMessage() + ")",
                    "Set a long random password in .env, e.g. openssl rand -hex 24.");
        }
    }

    @Override
    public void run(ApplicationArguments args) {
        IdentityProperties.Admin admin = properties.admin();
        if (admin.email().isBlank() || admin.password().isBlank()) {
            log.info("No initial administrator configured (IDENTITY_ADMIN_EMAIL / IDENTITY_ADMIN_PASSWORD)");
            return;
        }
        if (userRepository.existsByEmail(AuthService.normalizeEmail(admin.email()))) {
            return; // the .env password is not used any more (and was changed at the first login)
        }
        checkConfiguredPassword(admin, passwordPolicy); // a refused password stops the start
        try {
            User created = authService.createUser(admin.email(), admin.password(), EnumSet.of(Role.USER, Role.ADMIN),
                    true);
            auditService.record(null, AuditAction.ADMIN_BOOTSTRAP, created.getId(),
                    Map.of("roles", List.of(Role.USER.name(), Role.ADMIN.name())));
            log.info("Initial administrator created; the password from .env must be changed at the first login");
        } catch (ConflictException e) {
            // another instance created it at the same moment
            log.info("Initial administrator already exists");
        }
    }
}
