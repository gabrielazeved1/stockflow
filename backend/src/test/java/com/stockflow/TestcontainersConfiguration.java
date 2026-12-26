package com.stockflow;

import com.stockflow.support.TestTokens;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    // um único container para todos os contextos de teste
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:18-alpine"));

    // a chave jwt dos testes nasce a cada execução e é a mesma em todos os contextos, nada fica versionado
    private static final String JWT_SECRET = UUID.randomUUID() + "-" + UUID.randomUUID();

    @Bean(destroyMethod = "")
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return POSTGRES;
    }

    @Bean
    static DynamicPropertyRegistrar jwtSecretRegistrar() {
        return registry -> registry.add("stockflow.security.jwt.secret", () -> JWT_SECRET);
    }

    @Bean
    TestTokens testTokens(@Value("${stockflow.security.jwt.secret}") String secret) {
        return new TestTokens(secret);
    }
}
