package com.stockflow.dashboard.internal;

import com.stockflow.shared.DomainException;
import com.stockflow.shared.ProblemType;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

record DashboardPeriod(Instant from, Instant to) {

    private static final Duration DEFAULT_LENGTH = Duration.ofDays(30);
    private static final long MAX_DAYS = 366;

    static DashboardPeriod resolve(Instant from, Instant to, Instant now) {
        var end = to != null ? to : now;
        var start = from != null ? from : end.minus(DEFAULT_LENGTH);
        if (start.isAfter(end)) {
            throw invalid("O início deve ser anterior ou igual ao fim");
        }
        if (Duration.between(start, end).compareTo(Duration.ofDays(MAX_DAYS)) > 0) {
            throw invalid("O período máximo é de " + MAX_DAYS + " dias");
        }
        return new DashboardPeriod(start, end);
    }

    private static DomainException invalid(String message) {
        return new DomainException(ProblemType.VALIDATION_ERROR, "Um ou mais campos são inválidos.",
                Map.of("errors", List.of(Map.of("field", "from", "message", message))));
    }
}
