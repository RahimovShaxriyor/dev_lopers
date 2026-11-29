package uz.devlopers.identity.service;

import io.micrometer.core.instrument.Metrics;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import uz.devlopers.common.exception.ApiException;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.UnauthorizedException;
import uz.devlopers.common.security.CurrentUser;
import uz.devlopers.identity.audit.AuditService;
import uz.devlopers.identity.audit.ClientIp;
import uz.devlopers.identity.config.IdentityProperties;
import uz.devlopers.identity.dto.ChangePasswordRequest;
import uz.devlopers.identity.dto.LoginRequest;
import uz.devlopers.identity.dto.RegisterRequest;
import uz.devlopers.identity.dto.TokenResponse;
import uz.devlopers.identity.dto.UserResponse;
import uz.devlopers.identity.entity.AuditAction;
import uz.devlopers.identity.entity.Role;
import uz.devlopers.identity.entity.User;
import uz.devlopers.identity.entity.UserStatus;
import uz.devlopers.identity.repository.UserRepository;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicy passwordPolicy;
    private final AccessTokenIssuer accessTokenIssuer;
    private final RefreshTokenService refreshTokenService;
    private final UserMapper userMapper;
    private final LoginLockout loginLockout;
    private final AuditService auditService;
    private final IdentityProperties properties;
    private final Clock clock;
    private final TransactionTemplate transaction;
    /** Checked when the e-mail is unknown, so "no such user" takes as long as "wrong password". */
    private final String dummyHash;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                       PasswordPolicy passwordPolicy, AccessTokenIssuer accessTokenIssuer,
                       RefreshTokenService refreshTokenService, UserMapper userMapper,
                       LoginLockout loginLockout, AuditService auditService,
                       IdentityProperties properties, Clock clock, PlatformTransactionManager transactionManager) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.passwordPolicy = passwordPolicy;
        this.accessTokenIssuer = accessTokenIssuer;
        this.refreshTokenService = refreshTokenService;
        this.userMapper = userMapper;
        this.loginLockout = loginLockout;
        this.auditService = auditService;
        this.properties = properties;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
        this.dummyHash = passwordEncoder.encode("dummy-password-for-timing");
    }

    /** Creates a user with role USER. */
    public UserResponse register(RegisterRequest request) {
        return userMapper.toResponse(createUser(request.email(), request.password(), EnumSet.of(Role.USER)));
    }

    /** Used by registration. */
    public User createUser(String rawEmail, String password, EnumSet<Role> roles) {
        return createUser(rawEmail, password, roles, false);
    }

    /**
     * Used by registration and by the admin bootstrap ({@code mustChangePassword=true}: the password comes from .env).
     */
    public User createUser(String rawEmail, String password, EnumSet<Role> roles, boolean mustChangePassword) {
        passwordPolicy.check(password);
        String email = normalizeEmail(rawEmail);
        if (userRepository.existsByEmail(email)) {
            throw emailTaken();
        }
        Instant now = clock.instant();
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setRoles(roles);
        user.setMustChangePassword(mustChangePassword);
        user.setCreatedAt(now);
        user.setUpdatedAt(now);
        try {
            return userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // two registrations with the same e-mail at the same moment: the UNIQUE constraint decides
            throw emailTaken();
        }
    }

    /**
     * The same answer for an unknown e-mail and a wrong password: nobody can find out who is registered.
     * Wrong passwords are counted per e-mail (also unknown ones) and lock it for a while (ACCOUNT_LOCKED).
     * Whether the account is blocked is told only after the right password.
     */
    public TokenResponse login(LoginRequest request) {
        String email = normalizeEmail(request.email());
        String emailHash = LoginLockout.emailHash(email);
        try {
            loginLockout.beginAttempt(emailHash);
        } catch (ApiException e) {
            logFailure(emailHash, "locked");
            throw e;
        }
        Optional<User> user = userRepository.findByEmail(email);
        String hash = user.map(User::getPasswordHash).orElse(dummyHash);
        boolean passwordMatches = passwordEncoder.matches(request.password(), hash);
        if (user.isEmpty() || !passwordMatches) {
            logFailure(emailHash, "bad_credentials"); // already counted by beginAttempt
            throw new UnauthorizedException("INVALID_CREDENTIALS", "Invalid e-mail or password");
        }
        loginLockout.clear(emailHash);
        if (user.get().getStatus() == UserStatus.BLOCKED) {
            logFailure(emailHash, "blocked");
            throw accountBlocked();
        }
        return tokens(user.get(), refreshTokenService.startFamily(user.get().getId()));
    }

    /**
     * New access token + new refresh token. The roles and the status are read again, so role changes apply here
     * and a blocked user gets no new tokens (block also revokes all families; this check covers a refresh that
     * raced with the block).
     */
    public TokenResponse refresh(String refreshToken) {
        RefreshTokenService.Rotation rotation = refreshTokenService.rotate(refreshToken)
                .orElseThrow(AuthService::invalidRefreshToken);
        User user = userRepository.findById(rotation.userId()).orElseThrow(AuthService::invalidRefreshToken);
        if (user.getStatus() == UserStatus.BLOCKED) {
            refreshTokenService.revokeAllOfUser(user.getId());
            throw accountBlocked();
        }
        return tokens(user, rotation.newToken());
    }

    /**
     * Changes the password of the logged-in user. The current password is required (a stolen access token alone is
     * not enough); wrong current passwords count towards the lockout of the e-mail like wrong logins. Every refresh
     * token family of the user is revoked (all devices are logged out) and this device gets a new family.
     * The new password must differ from the current one (PASSWORD_UNCHANGED); a forced change (must_change_password)
     * ends here. The checks run outside the transaction (a counted failure must stay counted); the change itself (password,
     * revocation, audit entry, new family) is one transaction.
     */
    public TokenResponse changePassword(CurrentUser currentUser, ChangePasswordRequest request) {
        User user = parseUuid(currentUser.id()).flatMap(userRepository::findById)
                .orElseThrow(() -> new UnauthorizedException("UNAUTHORIZED", "Authentication required"));
        if (user.getStatus() == UserStatus.BLOCKED) {
            throw accountBlocked();
        }
        String emailHash = LoginLockout.emailHash(user.getEmail());
        loginLockout.beginAttempt(emailHash);
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            logFailure(emailHash, "wrong_current_password");
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CURRENT_PASSWORD", "The current password is wrong");
        }
        // the current password was right: a refused NEW password must not count towards the lockout
        loginLockout.clear(emailHash);
        passwordPolicy.check(request.newPassword());
        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            // a forced change (first administrator) must really replace the password from .env
            throw new ApiException(HttpStatus.BAD_REQUEST, "PASSWORD_UNCHANGED",
                    "The new password must differ from the current one");
        }
        String newHash = passwordEncoder.encode(request.newPassword());
        return transaction.execute(status -> {
            User fresh = userRepository.findById(user.getId())
                    .orElseThrow(() -> new UnauthorizedException("UNAUTHORIZED", "Authentication required"));
            if (fresh.getStatus() == UserStatus.BLOCKED) {
                throw accountBlocked(); // blocked meanwhile (a block committed later fails on the version instead)
            }
            fresh.setPasswordHash(newHash);
            fresh.setMustChangePassword(false);
            fresh.setUpdatedAt(clock.instant());
            userRepository.saveAndFlush(fresh);
            int revoked = refreshTokenService.revokeAllOfUser(fresh.getId());
            auditService.record(fresh.getId(), AuditAction.PASSWORD_CHANGED, fresh.getId(),
                    Map.of("revokedTokens", revoked));
            return tokens(fresh, refreshTokenService.startFamily(fresh.getId()));
        });
    }

    public void logout(String refreshToken) {
        refreshTokenService.revoke(refreshToken);
    }

    /** Client credentials for our own services. Secrets are compared in constant time. */
    public TokenResponse serviceToken(String clientId, String clientSecret) {
        String expected = properties.serviceClients().get(clientId);
        if (expected == null || expected.isBlank()
                || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                clientSecret.getBytes(StandardCharsets.UTF_8))) {
            throw new UnauthorizedException("INVALID_CLIENT", "Invalid client credentials");
        }
        AccessTokenIssuer.IssuedToken token = accessTokenIssuer.forService(clientId);
        return new TokenResponse(token.value(), TokenResponse.BEARER, token.expiresInSeconds(), null, null, null);
    }

    private TokenResponse tokens(User user, String refreshToken) {
        AccessTokenIssuer.IssuedToken access = accessTokenIssuer.forUser(user);
        return new TokenResponse(access.value(), TokenResponse.BEARER, access.expiresInSeconds(),
                refreshToken, refreshTokenService.ttlSeconds(), user.isMustChangePassword());
    }

    public static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static void logFailure(String emailHash, String reason) {
        // Prometheus: auth_login_failed_total{reason=...}
        Metrics.counter("auth.login.failed", "reason", reason).increment();
        log.warn("login_failed emailHash={} ip={} reason={}", LoginLockout.shortHash(emailHash), ClientIp.current(),
                reason);
    }

    private static Optional<UUID> parseUuid(String id) {
        try {
            return Optional.of(UUID.fromString(id));
        } catch (IllegalArgumentException e) {
            return Optional.empty(); // service tokens have "service:..." as subject
        }
    }

    private static ApiException accountBlocked() {
        return new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_BLOCKED", "This account is blocked");
    }

    private static ConflictException emailTaken() {
        return new ConflictException("EMAIL_ALREADY_REGISTERED", "This e-mail is already registered");
    }

    private static UnauthorizedException invalidRefreshToken() {
        return new UnauthorizedException("INVALID_REFRESH_TOKEN", "Refresh token is invalid or expired");
    }
}
