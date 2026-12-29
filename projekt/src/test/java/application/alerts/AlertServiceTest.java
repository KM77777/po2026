package application.alerts;

import application.execution.OperationError;
import application.history.EventQuery;
import application.importing.ImportRecord;
import application.repository.AlertRepository;
import application.repository.EventRepository;
import application.repository.RepositoryException;
import domain.Alert;
import domain.Detection;
import domain.DetectionKey;
import domain.Event;
import domain.EventKind;
import domain.RuleId;
import domain.Severity;
import infrastructure.persistence.LocalAlertRepository;
import infrastructure.persistence.LocalEventRepository;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class AlertServiceTest {
    private final UUID missing = UUID.randomUUID();
    private final Event event = new Event(UUID.randomUUID(), EventKind.OTHER, "test", Optional.empty(),
            Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), OptionalInt.empty());
    private final DetectionKey key = DetectionKey.of(new RuleId("blocked-ip"), List.of(event.id(), missing));
    private final Alert alert = Alert.from(new Detection(key, "Test", "Opis", Optional.empty()), Severity.HIGH, Instant.EPOCH);
    private final RepositoryException failure = new RepositoryException(new OperationError("Awaria odczytu."));
    private final TestAlerts alerts = new TestAlerts();
    private final TestEvents events = new TestEvents();
    private final AlertService service = new AlertService(alerts, events);

    @Test
    void skipsEventReadIfAlertIsMissingOrUnavailable() {
        assertTrue(service.loadAlertDetails(UUID.randomUUID()).isEmpty());
        assertThrows(NullPointerException.class, () -> service.loadAlertDetails(null));
        alerts.fail = true;
        assertSame(failure, assertThrows(RepositoryException.class, () -> service.loadAlertDetails(alert.id())));
        assertEquals(0, events.reads);
    }

    @Test
    void requestsExactlyTheKeyAndKeepsMissingIds() {
        AlertDetails details = service.loadAlertDetails(alert.id()).orElseThrow();
        assertEquals(alert, details.alert());
        assertEquals(List.of(event), details.relatedEvents().orElseThrow().found());
        assertEquals(Set.of(missing), details.relatedEvents().orElseThrow().missingIds());
        assertTrue(details.relatedEventsError().isEmpty());
        assertEquals(1, events.reads);
    }

    @Test
    void failedEventReadKeepsTheAlert() {
        events.fail = true;
        AlertDetails details = service.loadAlertDetails(alert.id()).orElseThrow();
        assertEquals(alert, details.alert());
        assertEquals(Optional.of(failure.error()), details.relatedEventsError());
        assertTrue(details.relatedEvents().isEmpty());
    }

    @Test
    void sqliteDistinguishesMissingSomeMissingAllAndUnavailableHistory(@TempDir Path directory) throws SQLException {
        Path file = directory.resolve("test.db");
        var localAlerts = new LocalAlertRepository(file);
        var localEvents = new LocalEventRepository(file);
        var subject = new AlertService(localAlerts, localEvents);
        localAlerts.saveNewBatch(List.of(alert));
        assertEquals(Set.of(missing, event.id()), subject.loadAlertDetails(alert.id()).orElseThrow()
                .relatedEvents().orElseThrow().missingIds());
        localEvents.saveBatch(List.of(new ImportRecord(event, "a".repeat(64), 1)));
        assertEquals(new RelatedEventsResult(List.of(event), Set.of(missing)),
                subject.loadAlertDetails(alert.id()).orElseThrow().relatedEvents().orElseThrow());
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + file);
             var statement = connection.createStatement()) {
            statement.executeUpdate("DROP TABLE events");
        }
        AlertDetails details = subject.loadAlertDetails(alert.id()).orElseThrow();
        assertTrue(details.relatedEventsError().isPresent());
        assertEquals(alert, details.alert());
        assertEquals(Optional.of(alert), localAlerts.findById(alert.id()));
    }

    private final class TestAlerts implements AlertRepository {
        private boolean fail;

        public Optional<Alert> findById(UUID id) {
            if (fail) {
                throw failure;
            }
            return Optional.of(alert).filter(item -> item.id().equals(id));
        }

        public Set<DetectionKey> findExistingKeys(Set<DetectionKey> keys) { throw new AssertionError(); }
        public AlertBatchResult saveNewBatch(List<Alert> batch) { throw new AssertionError(); }
        public List<Alert> findAlerts(AlertCriteria criteria) { throw new AssertionError(); }
        public ReviewResult markAsReviewed(UUID id) { throw new AssertionError(); }
    }

    private final class TestEvents implements EventRepository {
        private boolean fail;
        private int reads;

        public RelatedEventsResult findByIds(Set<UUID> ids) {
            reads++;
            assertEquals(Set.of(event.id(), missing), ids);
            if (fail) {
                throw failure;
            }
            return new RelatedEventsResult(List.of(event), Set.of(missing));
        }

        public List<Event> findAll() { throw new AssertionError(); }
        public List<Event> findEvents(EventQuery query) { throw new AssertionError(); }
        public Optional<Event> findById(UUID id) { throw new AssertionError(); }
        public int saveBatch(List<ImportRecord> records) { throw new AssertionError(); }
    }
}
