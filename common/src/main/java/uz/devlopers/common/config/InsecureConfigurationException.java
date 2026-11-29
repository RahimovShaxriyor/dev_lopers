package uz.devlopers.common.config;

/**
 * Thrown at startup when a secret or a production setting is unsafe (placeholder value, too short secret,
 * missing signing key, demo data in production). The service does not start; {@link InsecureConfigurationFailureAnalyzer}
 * prints the reason and what to change instead of a stack trace.
 */
public class InsecureConfigurationException extends IllegalStateException {

    private final String action;

    public InsecureConfigurationException(String message, String action) {
        super(message);
        this.action = action;
    }

    public String getAction() {
        return action;
    }
}
