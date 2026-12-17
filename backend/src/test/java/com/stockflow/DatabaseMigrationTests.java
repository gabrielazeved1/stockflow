package com.stockflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class DatabaseMigrationTests {

    @Autowired
    private JdbcClient jdbc;

    @Test
    void shouldInstallSearchExtensions() {
        var extensions = jdbc.sql("SELECT extname FROM pg_extension").query(String.class).list();

        assertThat(extensions).contains("unaccent", "pg_trgm");
    }

    @Test
    void shouldRemoveAccentsWithImmutableFunction() {
        var result = jdbc.sql("SELECT immutable_unaccent('Açúcar Orgânico')").query(String.class).single();

        assertThat(result).isEqualTo("Acucar Organico");
    }

    @Test
    void shouldBlockUpdateAndDeleteOnImmutableTables() {
        jdbc.sql("CREATE TABLE immutability_probe (id int)").update();
        jdbc.sql("""
                CREATE TRIGGER immutability_probe_guard
                BEFORE UPDATE OR DELETE ON immutability_probe
                FOR EACH ROW EXECUTE FUNCTION prevent_modification()
                """).update();
        jdbc.sql("INSERT INTO immutability_probe VALUES (1)").update();

        assertThatThrownBy(() -> jdbc.sql("UPDATE immutability_probe SET id = 2").update())
                .hasMessageContaining("imutável");
    }
}
