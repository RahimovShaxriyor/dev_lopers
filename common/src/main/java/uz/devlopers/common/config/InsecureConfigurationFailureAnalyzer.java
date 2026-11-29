package uz.devlopers.common.config;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Shows an unsafe configuration as "APPLICATION FAILED TO START / Description / Action" (registered in spring.factories). */
public class InsecureConfigurationFailureAnalyzer extends AbstractFailureAnalyzer<InsecureConfigurationException> {

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, InsecureConfigurationException cause) {
        return new FailureAnalysis("Unsafe configuration: " + cause.getMessage(), cause.getAction(), cause);
    }
}
