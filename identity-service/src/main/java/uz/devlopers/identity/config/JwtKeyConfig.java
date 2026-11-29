package uz.devlopers.identity.config;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import uz.devlopers.common.config.InsecureConfigurationException;
import uz.devlopers.common.config.ProductionProfileGuard;
import uz.devlopers.common.security.JwtProperties;
import uz.devlopers.common.security.JwtValidation;

/**
 * The RSA key that signs all access tokens (RS256). The private key never leaves this service;
 * the public part is published at /.well-known/jwks.json so other services can check signatures.
 * The key id ("kid") is the RFC 7638 thumbprint of the public key.
 */
@Configuration
public class JwtKeyConfig {

    private static final Logger log = LoggerFactory.getLogger(JwtKeyConfig.class);

    @Bean
    public RSAKey signingKey(IdentityProperties properties, Environment environment)
            throws GeneralSecurityException, IOException, JOSEException {
        KeyPair keyPair;
        if (properties.privateKeyFile().isBlank()
                && environment.acceptsProfiles(Profiles.of(ProductionProfileGuard.PROD))) {
            throw new InsecureConfigurationException("identity.private-key-file (JWT_PRIVATE_KEY_FILE) is not set in the "
                    + "prod profile", "Create a key with scripts/generate-jwt-key.sh and start with "
                    + "-f docker-compose.jwt-key.yml (see README, Production).");
        }
        if (properties.privateKeyFile().isBlank()) {
            log.warn("identity.private-key-file is not set: using a temporary RSA key. All tokens become invalid "
                    + "after a restart and several instances cannot share tokens. Do not use this in production.");
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            keyPair = generator.generateKeyPair();
        } else {
            keyPair = readPkcs8Pem(Path.of(properties.privateKeyFile()));
        }
        return new RSAKey.Builder((RSAPublicKey) keyPair.getPublic())
                .privateKey(keyPair.getPrivate())
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.RS256)
                .keyIDFromThumbprint()
                .build();
    }

    @Bean
    public JwtEncoder jwtEncoder(RSAKey signingKey) {
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(signingKey)));
    }

    /** identity-service checks its own tokens (for /api/users/**) with the same rules as the other services. */
    @Bean
    public JwtDecoder jwtDecoder(RSAKey signingKey, JwtProperties jwtProperties) throws JOSEException {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(signingKey.toRSAPublicKey()).build();
        decoder.setJwtValidator(JwtValidation.validator(jwtProperties.issuer(), jwtProperties.audience()));
        return decoder;
    }

    static KeyPair readPkcs8Pem(Path file) throws IOException, GeneralSecurityException {
        String pem = Files.readString(file);
        if (!pem.contains("-----BEGIN PRIVATE KEY-----")) {
            throw new IllegalStateException("Expected an unencrypted PKCS#8 PEM private key in " + file
                    + " (create it with scripts/generate-jwt-key.sh)");
        }
        String base64 = pem.replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s", "");
        KeyFactory keyFactory = KeyFactory.getInstance("RSA");
        RSAPrivateCrtKey privateKey = (RSAPrivateCrtKey) keyFactory.generatePrivate(
                new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)));
        if (privateKey.getModulus().bitLength() < 2048) {
            throw new IllegalStateException("RSA key must be at least 2048 bits");
        }
        RSAPublicKey publicKey = (RSAPublicKey) keyFactory.generatePublic(
                new RSAPublicKeySpec(privateKey.getModulus(), privateKey.getPublicExponent()));
        return new KeyPair(publicKey, privateKey);
    }
}
