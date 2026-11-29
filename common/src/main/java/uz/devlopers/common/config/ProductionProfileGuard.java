package uz.devlopers.common.config;

import java.util.Arrays;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Profiles;

/**
 * Checks of the {@code prod} profile, run before any bean is created (so before Flyway touches the database).
 * The production settings themselves (no Swagger, JSON logs) are in {@code config/application-prod.yml} of this module.
 * <ul>
 *   <li>{@code prod} together with {@code dev} is refused: dev loads demo events and seats;</li>
 *   <li>a Flyway location with demo data ({@code db/seed}) is refused;</li>
 *   <li>the database password must be set and must not be the placeholder from .env.example.</li>
 * </ul>
 * Secrets are checked in every profile ({@link SecretChecks}); identity-service also requires a permanent signing key in prod.
 * Registered in META-INF/spring.factories; runs after the config files are loaded (lowest precedence).
 */
public class ProductionProfileGuard implements EnvironmentPostProcessor, Ordered {

    public static final String PROD = "prod";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!environment.acceptsProfiles(Profiles.of(PROD))) {
            return;
        }
        if (environment.acceptsProfiles(Profiles.of("dev"))) {
            throw new InsecureConfigurationException("profiles 'prod' and 'dev' are active together",
                    "Remove 'dev' from SPRING_PROFILES_ACTIVE: it loads demo events and seats.");
        }
        String locations = environment.getProperty("spring.flyway.locations", "");
        if (Arrays.stream(locations.split(",")).anyMatch(location -> location.contains("db/seed"))) {
            throw new InsecureConfigurationException("spring.flyway.locations contains demo data: " + locations,
                    "Use only classpath:db/migration in production.");
        }
        String dbPassword = environment.getProperty("spring.datasource.password");
        if (environment.containsProperty("spring.datasource.url")
                && (dbPassword == null || dbPassword.isBlank() || SecretChecks.isPlaceholder(dbPassword))) {
            throw new InsecureConfigurationException("the database password (DB_PASSWORD) is empty or a placeholder",
                    "Set a long random database password in .env.");
        }
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
