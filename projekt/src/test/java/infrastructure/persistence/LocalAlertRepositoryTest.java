package infrastructure.persistence;

import application.alerts.AlertBatchResult;
import application.alerts.AlertCriteria;
import application.alerts.ReviewStatus;
import application.repository.RepositoryException;
import domain.Alert;
import domain.AlertStatus;
import domain.Detection;
import domain.DetectionKey;
import domain.IpAddress;
import domain.RuleId;
import domain.Severity;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static application.configuration.RuleConfigurationPolicy.*;
import static org.junit.jupiter.api.Assertions.*;

class LocalAlertRepositoryTest {
    @TempDir Path directory;
    private Path file;
    private LocalAlertRepository repository;
    private final UUID first = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private final UUID last = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");
    private final Instant time = Instant.parse("2026-01-02T03:04:05.123456789Z");
    private final DetectionKey key = DetectionKey.of(FAILED_LOGIN, List.of(last, first, last));
    private final Alert original = Alert.from(new Detection(key, "Login's test", "Opis próbny",
            Optional.of(IpAddress.parse("2001:db8::10"))), Severity.HIGH, time);
    private final Alert other = alert(BLOCKED_IP, List.of(first));

    private Alert alert(RuleId id, List<UUID> ids) {
        return Alert.from(new Detection(DetectionKey.of(id, ids), "Inny", "Inne dane", Optional.empty()),
                Severity.LOW, time.plusNanos(1));
    }

    @BeforeEach
    void open() {
        file = directory.resolve("alerty.db");
        repository = new LocalAlertRepository(file);
    }

    private void execute(String sql) throws SQLException {
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + file);
             var statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    @Test
    void persistsCanonicalKeyAndAllFieldsAcrossReopen() throws SQLException {
        assertEquals(new AlertBatchResult(2, 0), repository.saveNewBatch(List.of(original, other.asReviewed())));
        var reopened = new LocalAlertRepository(file);
        assertEquals(Optional.of(original), reopened.findById(original.id()));
        assertEquals(Optional.of(other.asReviewed()), reopened.findById(other.id()));
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + file);
             var query = connection.prepareStatement("SELECT event_ids FROM alerts WHERE id = ?")) {
            query.setString(1, original.id().toString());
            try (var rows = query.executeQuery()) {
                assertTrue(rows.next());
                assertEquals(first + "," + last, rows.getString(1));
            }
        }
        assertEquals(3, countLinks());
    }

    private int countLinks() throws SQLException {
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + file);
             var query = connection.prepareStatement("SELECT count(*) FROM alert_events");
             var rows = query.executeQuery()) {
            assertTrue(rows.next());
            return rows.getInt(1);
        }
    }

    @Test
    void sameKeyNeverReplacesOriginalAndDifferentRuleOrSetIsDistinct() throws SQLException {
        Alert duplicate = alert(FAILED_LOGIN, List.of(first, last));
        Alert differentRule = alert(MULTIPLE_PORTS, List.of(first, last));
        Alert differentSet = alert(FAILED_LOGIN, List.of(last));
        assertEquals(new AlertBatchResult(3, 2), repository.saveNewBatch(
                List.of(original, duplicate, original, differentRule, differentSet)));
        assertEquals(Set.of(key, differentRule.key()), repository.findExistingKeys(Set.of(key, differentRule.key(), other.key())));
        assertTrue(repository.findById(duplicate.id()).isEmpty());
        assertEquals(Optional.of(original), repository.findById(original.id()));
        assertEquals(ReviewStatus.UPDATED, repository.markAsReviewed(original.id()).status());
        assertEquals(new AlertBatchResult(0, 1), repository.saveNewBatch(List.of(duplicate)));
        assertEquals(Optional.of(original.asReviewed()), new LocalAlertRepository(file).findById(original.id()));
        assertEquals(5, countLinks());
    }

    @Test
    void filtersAtNanosecondPrecisionWithoutMutatingAlerts() {
        repository.saveNewBatch(List.of(original, other));
        var exact = new AlertCriteria(Optional.empty(), Optional.empty(), Optional.of(time), Optional.of(time));
        assertEquals(List.of(original), repository.findAlerts(exact));
        var criteria = new AlertCriteria(Optional.of(Severity.LOW), Optional.of(BLOCKED_IP),
                Optional.empty(), Optional.empty());
        assertEquals(List.of(other), repository.findAlerts(criteria));
        assertThrows(UnsupportedOperationException.class, repository.findAlerts(criteria)::clear);
        assertEquals(Optional.of(original), repository.findById(original.id()));
    }

    @Test
    void reviewIsIdempotentAndDoesNotWriteAgain() throws SQLException {
        assertEquals(ReviewStatus.NOT_FOUND, repository.markAsReviewed(original.id()).status());
        repository.saveNewBatch(List.of(original));
        var result = repository.markAsReviewed(original.id());
        assertEquals(ReviewStatus.UPDATED, result.status());
        assertEquals(Optional.of(original.asReviewed()), result.alert());
        rejectUpdates();
        var repeated = repository.markAsReviewed(original.id());
        assertEquals(ReviewStatus.ALREADY_REVIEWED, repeated.status());
        assertTrue(repeated.alert().isEmpty());
    }

    private void rejectUpdates() throws SQLException {
        execute("""
                CREATE TRIGGER reject_update BEFORE UPDATE ON alerts
                BEGIN SELECT RAISE(ABORT, 'internal test detail'); END
                """);
    }

    @Test
    void failedReviewLeavesPriorStatusAndHidesDatabaseDetails() throws SQLException {
        repository.saveNewBatch(List.of(original));
        rejectUpdates();
        RepositoryException failure = assertThrows(RepositoryException.class,
                () -> repository.markAsReviewed(original.id()));
        assertFalse(failure.toString().contains("internal test detail"));
        assertEquals(Optional.of(original), repository.findById(original.id()));
    }

    @Test
    void uuidConflictForAnotherKeyRollsBackWholeBatch() throws SQLException {
        repository.saveNewBatch(List.of(original));
        Alert conflict = new Alert(original.id(), DetectionKey.of(BLOCKED_IP, List.of(last)), "Test",
                "Description", time, Severity.HIGH, Optional.empty(), AlertStatus.UNREVIEWED);
        assertThrows(RepositoryException.class, () -> repository.saveNewBatch(List.of(other, conflict)));
        assertEquals(List.of(original), repository.findAlerts(new AlertCriteria()));
        assertEquals(2, countLinks());
    }

    @Test
    void linkFailureRollsBackBothTables() throws SQLException {
        execute("""
                CREATE TRIGGER reject_link BEFORE INSERT ON alert_events
                WHEN NEW.event_id = 'ffffffff-ffff-ffff-ffff-ffffffffffff'
                BEGIN SELECT RAISE(ABORT, 'test'); END
                """);
        assertThrows(RepositoryException.class, () -> repository.saveNewBatch(List.of(other, original)));
        assertTrue(repository.findAlerts(new AlertCriteria()).isEmpty());
        assertEquals(0, countLinks());
    }

    @Test
    void rejectsInconsistentLinkRowsAndRollsBackStatusChange() throws SQLException {
        repository.saveNewBatch(List.of(original));
        execute("DELETE FROM alert_events");
        assertThrows(RepositoryException.class, () -> repository.findById(original.id()));
        assertThrows(RepositoryException.class, () -> repository.markAsReviewed(original.id()));
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + file);
             var query = connection.prepareStatement("SELECT status FROM alerts");
             var rows = query.executeQuery()) {
            assertTrue(rows.next());
            assertEquals("UNREVIEWED", rows.getString(1));
        }
    }

    @Test
    void malformedStoredAlertIsNotMissing() throws SQLException {
        repository.saveNewBatch(List.of(original));
        execute("UPDATE alerts SET detected_at = 'bad-time'");
        assertThrows(RepositoryException.class, () -> repository.findById(original.id()));
        assertThrows(RepositoryException.class, () -> repository.findAlerts(new AlertCriteria()));
    }

    @Test
    void handlesEmptyCollectionsAndRejectsNulls() {
        assertEquals(new AlertBatchResult(0, 0), repository.saveNewBatch(List.of()));
        assertTrue(repository.findExistingKeys(Set.of()).isEmpty());
        assertThrows(NullPointerException.class, () -> repository.saveNewBatch(null));
        assertThrows(NullPointerException.class, () -> repository.findExistingKeys(null));
        assertThrows(NullPointerException.class, () -> repository.findById(null));
        assertThrows(NullPointerException.class, () -> repository.findAlerts(null));
        assertThrows(NullPointerException.class, () -> repository.markAsReviewed(null));
    }
}
