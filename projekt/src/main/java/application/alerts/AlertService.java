package application.alerts;

import application.repository.AlertRepository;
import application.repository.EventRepository;
import application.repository.RepositoryException;
import domain.Alert;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Odczytuje dane alertu i powiązania bez zmiany jego statusu. */
public final class AlertService {
    private final AlertRepository alerts;
    private final EventRepository events;

    public AlertService(AlertRepository alerts, EventRepository events) {
        this.alerts = Objects.requireNonNull(alerts, "alerts");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Brak alertu daje pusty Optional. Awaria odczytu alertu zgłasza RepositoryException.
     * Awaria odczytu zdarzeń zachowuje alert i dołącza bezpieczny opis problemu.
     */
    public Optional<AlertDetails> loadAlertDetails(UUID alertId) {
        return alerts.findById(Objects.requireNonNull(alertId, "alertId")).map(this::details);
    }

    private AlertDetails details(Alert alert) {
        try {
            RelatedEventsResult related = events.findByIds(Set.copyOf(alert.key().eventIds()));
            return new AlertDetails(alert, Optional.of(related), Optional.empty());
        } catch (RepositoryException ex) {
            return new AlertDetails(alert, Optional.empty(), Optional.of(ex.error()));
        }
    }
}
