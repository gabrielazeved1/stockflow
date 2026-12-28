package com.stockflow.support;

import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

// banco descartável com o esquema completo, para o que grava dados que não podem sujar o banco dos demais testes
public final class TemporaryDatabase implements AutoCloseable {

    private final JdbcClient admin;
    private final String name;
    private final DataSource dataSource;

    private TemporaryDatabase(JdbcClient admin, String name, DataSource dataSource) {
        this.admin = admin;
        this.name = name;
        this.dataSource = dataSource;
    }

    public static TemporaryDatabase migrated(JdbcClient admin, PostgreSQLContainer postgres) {
        var name = "tmp_" + UUID.randomUUID().toString().replace("-", "");
        admin.sql("CREATE DATABASE " + name).update();
        var dataSource = new DriverManagerDataSource(
                postgres.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + name + "$1"),
                postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        return new TemporaryDatabase(admin, name, dataSource);
    }

    public DataSource dataSource() {
        return dataSource;
    }

    public JdbcClient jdbc() {
        return JdbcClient.create(dataSource);
    }

    @Override
    public void close() {
        admin.sql("DROP DATABASE IF EXISTS " + name + " WITH (FORCE)").update();
    }
}
