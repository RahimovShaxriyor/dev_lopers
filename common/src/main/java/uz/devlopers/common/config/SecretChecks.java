package uz.devlopers.common.config;

import java.util.Locale;

/**
 * Startup checks of secrets, in every profile: a secret that is set must not be the placeholder from
 * .env.example ("change-me...") and must have at least {@value #MIN_SECRET_LENGTH} characters
 * ({@code openssl rand -hex 32} gives 64). An empty secret is left to the caller (some features are simply off
 * without one).
 */
public final class SecretChecks {

    public static final int MIN_SECRET_LENGTH = 32;
    /** The placeholder used in .env.example for every password and secret. */
    public static final String PLACEHOLDER = "change-me";

    private SecretChecks() {
    }

    public static boolean isPlaceholder(String value) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(PLACEHOLDER);
    }

    /**
     * @param name the property and the environment variable, e.g. {@code "ticket.qr.secret (QR_TOKEN_SECRET)"}
     */
    public static void requireStrongSecret(String name, String value) {
        if (value == null || value.isBlank()) {
            throw new InsecureConfigurationException(name + " is not set",
                    "Set it to a long random value, e.g. openssl rand -hex 32 (see .env.example).");
        }
        if (isPlaceholder(value)) {
            throw new InsecureConfigurationException(name + " still has the placeholder value from .env.example",
                    "Replace it with a long random value, e.g. openssl rand -hex 32.");
        }
        if (value.length() < MIN_SECRET_LENGTH) {
            throw new InsecureConfigurationException(
                    name + " is too short (" + value.length() + " characters, at least " + MIN_SECRET_LENGTH + ")",
                    "Use a long random value, e.g. openssl rand -hex 32.");
        }
    }
}
