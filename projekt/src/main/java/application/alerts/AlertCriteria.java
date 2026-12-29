package application.alerts;

import domain.Alert;
import domain.RuleId;
import domain.Severity;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** Wszystkie podane warunki muszą być spełnione. Obie granice czasu wykrycia są włączne. */
public record AlertCriteria(
        Optional<Severity> severity,
        Optional<RuleId> ruleId,
        Optional<Instant> from,
        Optional<Instant> to
) {
    public AlertCriteria {
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(ruleId, "ruleId");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (from.isPresent() && to.isPresent() && from.get().isAfter(to.get())) {
            throw new IllegalArgumentException("Time range is reversed");
        }
    }

    /** Pełna historia alertów. */
    public AlertCriteria() {
        this(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    public boolean matches(Alert alert) {
        Objects.requireNonNull(alert, "alert");
        return (severity.isEmpty() || severity.get() == alert.severity())
                && (ruleId.isEmpty() || ruleId.get().equals(alert.key().ruleId()))
                && (from.isEmpty() || !alert.detectedAt().isBefore(from.get()))
                && (to.isEmpty() || !alert.detectedAt().isAfter(to.get()));
    }
}
