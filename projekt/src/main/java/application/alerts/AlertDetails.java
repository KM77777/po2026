package application.alerts;

import application.execution.OperationError;
import domain.Alert;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Szczegóły dostępnego alertu z pełnym rozliczeniem żądanych ID albo błędem odczytu zdarzeń. */
public record AlertDetails(
        Alert alert,
        Optional<RelatedEventsResult> relatedEvents,
        Optional<OperationError> relatedEventsError
) {
    public AlertDetails {
        Objects.requireNonNull(alert, "alert");
        Objects.requireNonNull(relatedEvents, "relatedEvents");
        Objects.requireNonNull(relatedEventsError, "relatedEventsError");
        if (relatedEvents.isPresent() == relatedEventsError.isPresent()) {
            throw new IllegalArgumentException("Expected related events or a read error");
        }
        relatedEvents.ifPresent(result -> {
            Set<UUID> ids = new HashSet<>(result.missingIds());
            result.found().forEach(event -> ids.add(event.id()));
            if (!ids.equals(Set.copyOf(alert.key().eventIds()))) {
                throw new IllegalArgumentException("Event IDs do not match the alert");
            }
        });
    }
}
