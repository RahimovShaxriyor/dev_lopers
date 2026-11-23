package uz.devlopers.identity.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.UnauthorizedException;
import uz.devlopers.identity.config.IdentityProperties;
import uz.devlopers.identity.dto.LoginRequest;
import uz.devlopers.identity.dto.RegisterRequest;
import uz.devlopers.identity.dto.TokenResponse;
import uz.devlopers.identity.dto.UserResponse;
import uz.devlopers.identity.entity.Role;
import uz.devlopers.identity.entity.User;
import uz.devlopers.identity.repository.UserRepository;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicy passwordPolicy;
    private final AccessTokenIssuer accessTokenIssuer;
    private final RefreshTokenService refreshTokenService;
    private final UserMapper userMapper;
    private final IdentityProperties properties;
    private final Clock clock;
    /** Checked when the e-mail is unknown, so "no such user" takes as long as "wrong password". */
    private final String dummyHash;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                       PasswordPolicy passwordPolicy, AccessTokenIssuer accessTokenIssuer,
                       RefreshTokenService refreshTokenService, UserMapper userMapper,
                       IdentityProperties properties, Clock clock) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.passwordPolicy = passwordPolicy;
        this.accessTokenIssuer = accessTokenIssuer;
        this.refreshTokenService = refreshTokenService;
        this.userMapper = userMapper;
        this.properties = properties;
        this.clock = clock;
        this.dummyHash = passwordEncoder.encode("dummy-password-for-timing");
    }

    /** Creates a user with role USER. */
    public UserResponse register(RegisterRequest request) {
        return userMapper.toResponse(createUser(request.email(), request.password(), EnumSet.of(Role.USER)));
    }

    /** Used by registration and by the admin bootstrap. */
    public User createUser(String rawEmail, String password, EnumSet<Role> roles) {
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
        user.setCreatedAt(now);
        user.setUpdatedAt(now);
        try {
            return userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // two registrations with the same e-mail at the same moment: the UNIQUE constraint decides
            throw emailTaken();
        }
    }

    /** The same answer for an unknown e-mail and a wrong password: nobody can find out who is registered. */
    public TokenResponse login(LoginRequest request) {
        Optional<User> user = userRepository.findByEmail(normalizeEmail(request.email()));
        String hash = user.map(User::getPasswordHash).orElse(dummyHash);
        boolean passwordMatches = passwordEncoder.matches(request.password(), hash);
        if (user.isEmpty() || !passwordMatches) {
            throw new UnauthorizedException("INVALID_CREDENTIALS", "Invalid e-mail or password");
        }
        return tokens(user.get(), refreshTokenService.startFamily(user.get().getId()));
    }

    /** New access token + new refresh token. The roles are read again, so role changes apply here. */
    public TokenResponse refresh(String refreshToken) {
        RefreshTokenService.Rotation rotation = refreshTokenService.rotate(refreshToken)
                .orElseThrow(AuthService::invalidRefreshToken);
        User user = userRepository.findById(rotation.userId()).orElseThrow(AuthService::invalidRefreshToken);
        return tokens(user, rotation.newToken());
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
        return new TokenResponse(token.value(), TokenResponse.BEARER, token.expiresInSeconds(), null, null);
    }

    private TokenResponse tokens(User user, String refreshToken) {
        AccessTokenIssuer.IssuedToken access = accessTokenIssuer.forUser(user);
        return new TokenResponse(access.value(), TokenResponse.BEARER, access.expiresInSeconds(),
                refreshToken, refreshTokenService.ttlSeconds());
    }

    public static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static ConflictException emailTaken() {
        return new ConflictException("EMAIL_ALREADY_REGISTERED", "This e-mail is already registered");
    }

    private static UnauthorizedException invalidRefreshToken() {
        return new UnauthorizedException("INVALID_REFRESH_TOKEN", "Refresh token is invalid or expired");
    }
}
