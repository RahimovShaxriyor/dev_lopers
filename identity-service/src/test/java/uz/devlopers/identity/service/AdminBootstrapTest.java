package uz.devlopers.identity.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import uz.devlopers.common.config.InsecureConfigurationException;
import uz.devlopers.identity.config.IdentityProperties;

/** The administrator password from .env is checked at startup, before the service is ready. */
class AdminBootstrapTest {

    private final PasswordPolicy policy = new PasswordPolicy();

    @Test
    void placeholderShortAndCommonPasswordsStopTheStart() {
        assertThatThrownBy(() -> check("change-me-admin"))
                .isInstanceOf(InsecureConfigurationException.class)
                .hasMessageContaining("IDENTITY_ADMIN_PASSWORD")
                .hasMessageContaining("placeholder");
        assertThatThrownBy(() -> check("short"))
                .isInstanceOf(InsecureConfigurationException.class)
                .hasMessageContaining("PASSWORD_TOO_SHORT");
        assertThatThrownBy(() -> check("password1"))
                .isInstanceOf(InsecureConfigurationException.class)
                .hasMessageContaining("PASSWORD_TOO_COMMON");
    }

    @Test
    void goodOrMissingPasswordsAreAccepted() {
        assertThatCode(() -> check("f3c9b0e2a7d14c55b8e1")).doesNotThrowAnyException();
        // no administrator configured: nothing to check
        assertThatCode(() -> AdminBootstrap.checkConfiguredPassword(new IdentityProperties.Admin("", ""), policy))
                .doesNotThrowAnyException();
    }

    private void check(String password) {
        AdminBootstrap.checkConfiguredPassword(new IdentityProperties.Admin("admin@example.com", password), policy);
    }
}
