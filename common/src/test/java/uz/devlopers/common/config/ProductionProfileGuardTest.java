package uz.devlopers.common.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class ProductionProfileGuardTest {

    private final ProductionProfileGuard guard = new ProductionProfileGuard();

    @Test
    void prodRefusesDemoDataAndPlaceholderDatabasePasswords() {
        assertThatThrownBy(() -> guard.postProcessEnvironment(prod("dev").withProperty("spring.datasource.password", "x"), null))
                .isInstanceOf(InsecureConfigurationException.class)
                .hasMessageContaining("'prod' and 'dev'");
        assertThatThrownBy(() -> guard.postProcessEnvironment(prod()
                .withProperty("spring.flyway.locations", "classpath:db/migration,classpath:db/seed"), null))
                .hasMessageContaining("demo data");
        assertThatThrownBy(() -> guard.postProcessEnvironment(prod()
                .withProperty("spring.datasource.url", "jdbc:postgresql://db/x")
                .withProperty("spring.datasource.password", "change-me"), null))
                .hasMessageContaining("DB_PASSWORD");
    }

    @Test
    void otherProfilesAndGoodProductionSettingsPass() {
        MockEnvironment dev = new MockEnvironment().withProperty("spring.datasource.url", "jdbc:postgresql://db/x")
                .withProperty("spring.datasource.password", "change-me");
        dev.setActiveProfiles("dev");
        assertThatCode(() -> guard.postProcessEnvironment(dev, null)).doesNotThrowAnyException();
        assertThatCode(() -> guard.postProcessEnvironment(prod()
                .withProperty("spring.flyway.locations", "classpath:db/migration")
                .withProperty("spring.datasource.url", "jdbc:postgresql://db/x")
                .withProperty("spring.datasource.password", "0f3c9b0e2a7d14c55b8e1a2b"), null))
                .doesNotThrowAnyException();
    }

    private static MockEnvironment prod(String... more) {
        MockEnvironment environment = new MockEnvironment();
        String[] profiles = new String[more.length + 1];
        profiles[0] = ProductionProfileGuard.PROD;
        System.arraycopy(more, 0, profiles, 1, more.length);
        environment.setActiveProfiles(profiles);
        return environment;
    }
}
