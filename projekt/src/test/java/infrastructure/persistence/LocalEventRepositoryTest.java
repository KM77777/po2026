package infrastructure.persistence;

import application.alerts.RelatedEventsResult;
import application.history.EventQuery;
import application.history.EventSort;
import application.importing.ImportRecord;
import application.repository.RepositoryException;
import domain.Event;
import domain.EventKind;
import domain.IpAddress;
import domain.LoginOutcome;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class LocalEventRepositoryTest {
    @TempDir Path directory;
    private Path db;
    private LocalEventRepository repository;
    private final Instant time = Instant.parse("2026-01-01T10:00:00.123456789Z");
    private final Event login = new Event(UUID.randomUUID(), EventKind.LOGIN, "sshd", Optional.of(time),
            Optional.of("O'Brien"), Optional.of(LoginOutcome.FAILURE), Optional.of(IpAddress.parse("192.0.2.1")),
            Optional.empty(), OptionalInt.empty());
    private final Event connection = new Event(UUID.randomUUID(), EventKind.CONNECTION, "ufw",
            Optional.of(time.plusNanos(1)), Optional.of("UFW BLOCK TCP"), Optional.empty(),
            Optional.of(IpAddress.parse("2001:db8::1")), Optional.of(IpAddress.parse("2001:db8::2")),
            OptionalInt.of(65535));
    private final Event other = new Event(UUID.randomUUID(), EventKind.OTHER, "test", Optional.empty(),
            Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), OptionalInt.empty());

    @BeforeEach
    void open() {
        db = directory.resolve("historia próbna.db");
        repository = new LocalEventRepository(db);
    }

    private ImportRecord record(Event event, long line) {
        return new ImportRecord(event, "a".repeat(64), line);
    }

    @Test
    void restoresAllFieldsAfterReopeningAndPreservesNulls() {
        assertTrue(Files.isRegularFile(db));
        assertEquals(3, repository.saveBatch(List.of(record(connection, 1), record(other, 2), record(login, Long.MAX_VALUE))));
        LocalEventRepository reopened = new LocalEventRepository(db);
        assertEquals(Set.of(connection, other, login), Set.copyOf(reopened.findAll()));
        assertEquals(Optional.of(login), reopened.findById(login.id()));
        assertThrows(UnsupportedOperationException.class, reopened.findAll()::clear);
    }

    @Test
    void filtersAndOrdersUsingQueryContract() {
        repository.saveBatch(List.of(record(other, 1), record(login, 2), record(connection, 3)));
        assertEquals(List.of(connection, login, other), repository.findEvents(new EventQuery()));
        EventQuery query = new EventQuery(Optional.of("O'BRIEN"), Optional.of(EventKind.LOGIN), Optional.empty(),
                Optional.of(time), Optional.of(time), EventSort.TIME, false);
        assertEquals(List.of(login), repository.findEvents(query));
    }

    @Test
    void returnsMissingIdsSeparately() {
        repository.saveBatch(List.of(record(connection, 1), record(login, 2)));
        RelatedEventsResult result = repository.findByIds(Set.of(other.id(), login.id()));
        assertEquals(List.of(login), result.found());
        assertEquals(Set.of(other.id()), result.missingIds());
        assertTrue(repository.findById(other.id()).isEmpty());
        assertEquals(new RelatedEventsResult(List.of(), Set.of()), repository.findByIds(Set.of()));
    }

    @Test
    void deduplicatesOnlyFileAndLineInsideAndAcrossBatches() {
        assertEquals(1, repository.saveBatch(List.of(record(login, 1), record(connection, 1))));
        assertEquals(0, repository.saveBatch(List.of(record(other, 1))));
        assertEquals(List.of(login), repository.findAll());
        assertEquals(2, repository.saveBatch(List.of(record(connection, 2), new ImportRecord(other, "b".repeat(64), 1))));
    }

    @Test
    void uuidConflictRollsBackEarlierInsertWithoutChangingHistory() {
        repository.saveBatch(List.of(record(login, 1)));
        RepositoryException failure = assertThrows(RepositoryException.class,
                () -> repository.saveBatch(List.of(record(connection, 2), record(login, 3))));
        assertFalse(failure.getMessage().contains("SQL"));
        assertNull(failure.getCause());
        assertEquals(List.of(login), repository.findAll());
        assertEquals(1, repository.saveBatch(List.of(record(connection, 2))));
    }

    @Test
    void hidesMalformedStoredValuesAndSqlFailures() throws SQLException {
        repository.saveBatch(List.of(record(login, 1)));
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + db);
             var sql = connection.createStatement()) {
            sql.executeUpdate("UPDATE events SET occurred_at = 'synthetic-invalid-value'");
            RepositoryException failure = assertThrows(RepositoryException.class, repository::findAll);
            assertFalse(failure.toString().contains("synthetic-invalid-value"));
            sql.executeUpdate("DROP TABLE events");
            assertThrows(RepositoryException.class, () -> repository.findById(login.id()));
        }
    }

    @Test
    void emptyBatchAndInvalidArgumentsDoNotChangeHistory() {
        assertEquals(0, repository.saveBatch(List.of()));
        assertThrows(NullPointerException.class, () -> repository.saveBatch(null));
        assertThrows(NullPointerException.class, () -> repository.findById(null));
        assertThrows(NullPointerException.class, () -> repository.findByIds(null));
        assertThrows(NullPointerException.class, () -> repository.findEvents(null));
        assertTrue(repository.findAll().isEmpty());
    }
}
