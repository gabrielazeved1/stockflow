package com.stockflow.dashboard.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stockflow.shared.DomainException;
import com.stockflow.shared.ProblemType;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DashboardPeriodTests {

    private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");

    @Test
    void shouldDefaultToLastThirtyDaysWhenNoBoundIsGiven() {
        var period = DashboardPeriod.resolve(null, null, NOW);

        assertThat(period.to()).isEqualTo(NOW);
        assertThat(period.from()).isEqualTo(NOW.minus(Duration.ofDays(30)));
    }

    @Test
    void shouldEndNowWhenOnlyStartIsGiven() {
        var from = Instant.parse("2026-12-01T00:00:00Z");

        var period = DashboardPeriod.resolve(from, null, NOW);

        assertThat(period.from()).isEqualTo(from);
        assertThat(period.to()).isEqualTo(NOW);
    }

    @Test
    void shouldStartThirtyDaysBeforeEndWhenOnlyEndIsGiven() {
        var to = Instant.parse("2026-06-30T00:00:00Z");

        var period = DashboardPeriod.resolve(null, to, NOW);

        assertThat(period.to()).isEqualTo(to);
        assertThat(period.from()).isEqualTo(to.minus(Duration.ofDays(30)));
    }

    @Test
    void shouldKeepBothBoundsWhenGiven() {
        var from = Instant.parse("2026-11-01T00:00:00Z");
        var to = Instant.parse("2026-11-15T00:00:00Z");

        var period = DashboardPeriod.resolve(from, to, NOW);

        assertThat(period).isEqualTo(new DashboardPeriod(from, to));
    }

    @Test
    void shouldRejectStartAfterEndOnTheFromField() {
        var from = Instant.parse("2026-12-02T00:00:00Z");
        var to = Instant.parse("2026-12-01T00:00:00Z");

        assertThatThrownBy(() -> DashboardPeriod.resolve(from, to, NOW))
                .isInstanceOfSatisfying(DomainException.class, ex -> {
                    assertThat(ex.type()).isEqualTo(ProblemType.VALIDATION_ERROR);
                    assertThat(firstError(ex)).containsEntry("field", "from")
                            .containsEntry("message", "O início deve ser anterior ou igual ao fim");
                });
    }

    @Test
    void shouldAcceptStartEqualToEndAsEmptyPeriod() {
        var instant = Instant.parse("2026-12-01T00:00:00Z");

        var period = DashboardPeriod.resolve(instant, instant, NOW);

        assertThat(period.from()).isEqualTo(period.to());
    }

    @Test
    void shouldAcceptExactlyThreeHundredSixtySixDays() {
        var to = Instant.parse("2026-12-01T00:00:00Z");
        var from = to.minus(Duration.ofDays(366));

        var period = DashboardPeriod.resolve(from, to, NOW);

        assertThat(period.from()).isEqualTo(from);
    }

    @Test
    void shouldRejectMoreThanThreeHundredSixtySixDays() {
        var to = Instant.parse("2026-12-01T00:00:00Z");
        var from = to.minus(Duration.ofDays(366)).minusSeconds(1);

        assertThatThrownBy(() -> DashboardPeriod.resolve(from, to, NOW))
                .isInstanceOfSatisfying(DomainException.class, ex -> {
                    assertThat(ex.type()).isEqualTo(ProblemType.VALIDATION_ERROR);
                    assertThat(firstError(ex)).containsEntry("field", "from")
                            .containsEntry("message", "O período máximo é de 366 dias");
                });
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> firstError(DomainException ex) {
        return ((List<Map<String, Object>>) ex.properties().get("errors")).get(0);
    }
}
