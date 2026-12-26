package com.stockflow.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;

class JwtPropertiesTests {

    private static final String SECRET_PROPERTY = "stockflow.security.jwt.secret=";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
            .withUserConfiguration(PropertiesConfiguration.class);

    @Test
    void shouldFailToStartWhenSecretIsMissing() {
        runner.run(context -> assertThat(context).hasFailed());
    }

    @Test
    void shouldFailToStartWhenSecretIsBlank() {
        runner.withPropertyValues(SECRET_PROPERTY).run(context -> assertThat(context).hasFailed());
    }

    @Test
    void shouldFailToStartWhenSecretHasLessThan32Characters() {
        runner.withPropertyValues(SECRET_PROPERTY + "x".repeat(31))
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void shouldStartWithA32CharacterSecretAndUseDefaultTtls() {
        runner.withPropertyValues(SECRET_PROPERTY + "x".repeat(32)).run(context -> {
            assertThat(context).hasNotFailed();
            var properties = context.getBean(JwtProperties.class);
            assertThat(properties.accessTtl()).isEqualTo(Duration.ofMinutes(15));
            assertThat(properties.refreshTtl()).isEqualTo(Duration.ofDays(7));
        });
    }

    @Test
    void shouldReadConfiguredTtls() {
        runner.withPropertyValues(SECRET_PROPERTY + "x".repeat(32),
                "stockflow.security.jwt.access-ttl=1m", "stockflow.security.jwt.refresh-ttl=2h").run(context -> {
                    var properties = context.getBean(JwtProperties.class);
                    assertThat(properties.accessTtl()).isEqualTo(Duration.ofMinutes(1));
                    assertThat(properties.refreshTtl()).isEqualTo(Duration.ofHours(2));
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(JwtProperties.class)
    static class PropertiesConfiguration {
    }
}
