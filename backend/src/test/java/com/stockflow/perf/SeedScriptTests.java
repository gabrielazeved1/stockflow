package com.stockflow.perf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

// a guarda tem que barrar antes de qualquer conexão, por isso o PATH não tem psql
class SeedScriptTests {

    private static final Path SCRIPT = Path.of("perf/seed.sh").toAbsolutePath();
    private static final String LOCAL_URL = "postgresql://u:p@localhost:5545/stockflow";

    private record Result(int exitCode, String output) {
    }

    @Test
    void shouldRefuseRemoteHostBeforeConnecting() throws Exception {
        var result = run(Map.of("DATABASE_URL", "postgresql://u:p@db.exemplo.com:5432/x",
                "STOCKFLOW_REF_PASSWORD", "senha-com-dez-ou-mais"));

        assertThat(result.exitCode()).isNotZero();
        assertThat(result.output()).contains("banco local").doesNotContain("command not found");
    }

    @Test
    void shouldRefuseRemoteHostHiddenInAQueryParameter() throws Exception {
        var result = run(Map.of("DATABASE_URL", "postgresql://u:p@localhost/x?host=db.exemplo.com",
                "STOCKFLOW_REF_PASSWORD", "senha-com-dez-ou-mais"));

        assertThat(result.exitCode()).isNotZero();
        assertThat(result.output()).contains("banco local").doesNotContain("command not found");
    }

    @Test
    void shouldRefuseMissingPassword() throws Exception {
        var result = run(Map.of("DATABASE_URL", LOCAL_URL));

        assertThat(result.exitCode()).isNotZero();
        assertThat(result.output()).contains("STOCKFLOW_REF_PASSWORD").doesNotContain("command not found");
    }

    @Test
    void shouldRefuseShortPassword() throws Exception {
        var result = run(Map.of("DATABASE_URL", LOCAL_URL, "STOCKFLOW_REF_PASSWORD", "123456789"));

        assertThat(result.exitCode()).isNotZero();
        assertThat(result.output()).contains("10 caracteres").doesNotContain("command not found");
    }

    @Test
    void shouldAcceptLocalHostsAndOnlyThenLookForPsql() throws Exception {
        for (var url : new String[] {LOCAL_URL, "postgresql://u:p@127.0.0.1:5545/x", "postgresql://u:p@[::1]:5545/x"}) {
            var result = run(Map.of("DATABASE_URL", url, "STOCKFLOW_REF_PASSWORD", "senha-com-dez-ou-mais"));

            assertThat(result.exitCode()).as(url).isNotZero();
            assertThat(result.output()).as(url).contains("psql").doesNotContain("banco local");
        }
    }

    private static Result run(Map<String, String> environment) throws IOException, InterruptedException {
        assumeThat(System.getProperty("os.name").toLowerCase()).doesNotContain("win");
        var builder = new ProcessBuilder("/bin/bash", SCRIPT.toString()).redirectErrorStream(true);
        builder.environment().clear();
        builder.environment().put("PATH", "/usr/bin:/bin");
        builder.environment().putAll(environment);
        var process = builder.start();
        var output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(process.waitFor(30, TimeUnit.SECONDS)).as("o script terminou").isTrue();
        return new Result(process.exitValue(), output);
    }
}
