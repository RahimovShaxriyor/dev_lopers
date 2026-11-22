package uz.devlopers.common.config;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Import;
import uz.devlopers.common.exception.GlobalExceptionHandler;

/**
 * Registered in META-INF/spring/...AutoConfiguration.imports, so every service that depends on
 * the common module gets the shared error handler and Clock without extra configuration.
 */
@AutoConfiguration
@Import({GlobalExceptionHandler.class, ClockConfig.class})
public class CommonWebAutoConfiguration {
}
