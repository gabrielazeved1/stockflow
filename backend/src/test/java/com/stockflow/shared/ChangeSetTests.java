package com.stockflow.shared;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ChangeSetTests {

    @Test
    void shouldIgnoreBigDecimalThatOnlyChangesScale() {
        var changes = new ChangeSet();

        changes.change("salePrice", new BigDecimal("10.0"), new BigDecimal("10.00"));

        assertThat(changes.isEmpty()).isTrue();
    }

    @Test
    void shouldRecordBigDecimalAsPlainText() {
        var changes = new ChangeSet();

        changes.change("salePrice", new BigDecimal("10"), new BigDecimal("12.5"));
        changes.change("costPrice", new BigDecimal("1E+3"), new BigDecimal("0.0001"));

        assertThat(changes.asMap()).containsEntry("salePrice", Map.of("from", "10", "to", "12.5"))
                .containsEntry("costPrice", Map.of("from", "1000", "to", "0.0001"));
    }

    @Test
    void shouldRecordEnumByName() {
        var changes = new ChangeSet();

        changes.change("unit", Sample.FIRST, Sample.SECOND);

        assertThat(changes.asMap()).containsEntry("unit", Map.of("from", "FIRST", "to", "SECOND"));
    }

    @Test
    void shouldRecordCreationWithNullFrom() {
        var changes = new ChangeSet();

        changes.change("name", null, "Café");

        var entry = (Map<?, ?>) changes.asMap().get("name");
        assertThat(entry.get("from")).isNull();
        assertThat(entry.get("to")).isEqualTo("Café");
    }

    @Test
    void shouldIgnoreNullToNull() {
        var changes = new ChangeSet();

        changes.change("description", null, null);

        assertThat(changes.isEmpty()).isTrue();
    }

    @Test
    void shouldKeepStringBooleanAndLongAsTheyAre() {
        var changes = new ChangeSet();

        changes.change("name", "a", "b");
        changes.change("active", true, false);
        changes.change("parentId", 1L, 2L);

        assertThat(changes.asMap()).containsEntry("name", Map.of("from", "a", "to", "b"))
                .containsEntry("active", Map.of("from", true, "to", false))
                .containsEntry("parentId", Map.of("from", 1L, "to", 2L));
    }

    @Test
    void shouldIgnoreEqualValues() {
        var changes = new ChangeSet();

        changes.change("name", "same", "same");
        changes.change("active", true, true);

        assertThat(changes.isEmpty()).isTrue();
    }

    @Test
    void shouldKeepInsertionOrder() {
        var changes = new ChangeSet();

        changes.change("z", 1L, 2L);
        changes.change("a", 1L, 2L);
        changes.change("m", 1L, 2L);

        assertThat(List.copyOf(changes.asMap().keySet())).containsExactly("z", "a", "m");
    }

    private enum Sample {
        FIRST, SECOND
    }
}
