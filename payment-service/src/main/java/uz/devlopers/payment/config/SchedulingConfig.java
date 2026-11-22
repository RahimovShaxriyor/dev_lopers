package uz.devlopers.payment.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Background jobs can be switched off with {@code payment.scheduling.enabled=false} (used in tests). */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "payment.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
