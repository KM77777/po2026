package infrastructure.persistence;

import application.history.EventQuery;
import application.history.EventSort;
import application.importing.ImportIssue;
import application.importing.ImportIssueKind;
import application.importing.ImportResult;
import application.importing.LogImporter;
import domain.Event;
import domain.EventKind;
import domain.IpAddress;
import domain.LoginOutcome;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class ImportIntegrationTest {
    private static final String SSH = "2026-01-01T10:00:00Z host sshd[1]: Failed password for demo from 192.0.2.1 port 22 ssh2";
    private static final String UFW = "2026-01-01T10:01:00Z host kernel: [UFW BLOCK] SRC=192.0.2.1 DST=192.0.2.2 PROTO=TCP SPT=1 DPT=2";
    @TempDir Path directory;
    private Path db;
    private LocalEventRepository repository;
    private LogImporter importer;

    @BeforeEach
    void open() {
        db = directory.resolve("history.db");
        repository = new LocalEventRepository(db);
        importer = new LogImporter(repository);
    }

    private Path file(String name, String content) throws IOException {
        return Files.writeString(directory.resolve(name), content);
    }

    @Test
    void readsBothSampleFilesThenFiltersPersistentHistory() {
        ImportResult result = importer.importFiles(List.of(Path.of("sample-logs/auth.log"), Path.of("sample-logs/ufw.log")));
        assertEquals(5, result.savedCount());
        assertTrue(result.issues().isEmpty());
        List<Event> history = new LocalEventRepository(db).findEvents(new EventQuery());
        assertEquals(5, history.size());
        assertEquals("UFW ALLOW UDP", history.getFirst().description().orElseThrow());
        assertEquals(53, history.getFirst().destinationPort().orElseThrow());
        assertEquals(LoginOutcome.SUCCESS, history.get(2).loginOutcome().orElseThrow());
        assertEquals(LoginOutcome.FAILURE, history.getLast().loginOutcome().orElseThrow());
        assertTrue(history.stream().noneMatch(event -> event.toString().contains("demo")));
        Instant at = Instant.parse("2026-12-01T10:00:01.123456789Z");
        EventQuery query = new EventQuery(Optional.of("2001:db8::1"), Optional.of(EventKind.LOGIN),
                Optional.of("sshd"), Optional.of(at), Optional.of(at), EventSort.TIME, true);
        assertEquals(List.of(history.get(3)), repository.findEvents(query));
        assertEquals(IpAddress.parse("2001:db8::1"), history.get(3).sourceIp().orElseThrow());
    }

    @Test
    void continuesAcrossFileProblemsAndPreservesPhysicalPositions() throws IOException, SQLException {
        ImportResult result = importer.importFiles(List.of(file("empty", ""), directory.resolve("missing"),
                file("unknown", "unknown\n"), file("mixed", "\r\n" + SSH + "\r\nbad\r\n" + UFW + "\r\n" + SSH)));
        assertEquals(2, result.savedCount());
        assertEquals(3, result.invalidCount());
        assertEquals(new ImportIssue(2, OptionalLong.empty(), ImportIssueKind.FILE_READ_FAILURE), result.issues().get(0));
        assertEquals(new ImportIssue(3, OptionalLong.empty(), ImportIssueKind.UNSUPPORTED_FORMAT), result.issues().get(1));
        assertEquals(List.of(1L, 3L, 4L), result.recordErrors().stream()
                .map(issue -> issue.recordNumber().orElseThrow()).toList());
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + db);
             var query = connection.prepareStatement("SELECT line_number FROM events ORDER BY line_number");
             var rows = query.executeQuery()) {
            assertTrue(rows.next());
            assertEquals(2, rows.getLong(1));
            assertTrue(rows.next());
            assertEquals(5, rows.getLong(1));
            assertFalse(rows.next());
        }
    }

    @Test
    void identicalBytesPreserveUuidsButLinePositionsAreDistinct() throws IOException {
        Path first = file("original", SSH + "\n" + SSH + "\n");
        Path copy = Files.copy(first, directory.resolve("copy"));
        assertEquals(2, importer.importFiles(List.of(first, copy)).savedCount());
        List<Event> original = repository.findEvents(new EventQuery());
        assertNotEquals(original.getFirst().id(), original.getLast().id());
        assertEquals(0, importer.importFiles(List.of(first)).savedCount());
        assertEquals(0, importer.importFiles(List.of(copy)).savedCount());
        assertEquals(original, repository.findEvents(new EventQuery()));
        Files.writeString(first, SSH + "\n", StandardOpenOption.APPEND);
        assertEquals(3, importer.importFiles(List.of(first)).savedCount());
        assertEquals(5, repository.findAll().size());
    }

    @Test
    void lineEndingsAffectDigest() throws IOException {
        Path lf = file("lf", SSH + "\n");
        Path crlf = file("crlf", SSH + "\r\n");
        assertEquals(2, importer.importFiles(List.of(lf, crlf)).savedCount());
    }

    @Test
    void lateDecodingErrorDiscardsOnlyThatFileAndRetainsKnownInvalidLines() throws IOException {
        Path partial = file("partial", SSH + "\nbad\n" + (SSH + "\n").repeat(300));
        Files.write(partial, new byte[]{(byte) 0xff}, StandardOpenOption.APPEND);
        ImportResult result = importer.importFiles(List.of(partial, file("next", UFW)));
        assertEquals(1, result.savedCount());
        assertEquals(List.of(new ImportIssue(1, OptionalLong.of(2), ImportIssueKind.INVALID_RECORD),
                new ImportIssue(1, OptionalLong.empty(), ImportIssueKind.FILE_READ_FAILURE)), result.issues());
        assertEquals(List.of(EventKind.CONNECTION), repository.findAll().stream().map(Event::kind).toList());
    }

    @Test
    void failureInSecondFileRollsBackWholeBatch() throws SQLException, IOException {
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + db);
             var statement = connection.createStatement()) {
            statement.executeUpdate("""
                    CREATE TRIGGER reject_test_connection BEFORE INSERT ON events
                    WHEN NEW.kind = 'CONNECTION'
                    BEGIN SELECT RAISE(ABORT, 'synthetic database detail'); END
                    """);
        }
        ImportResult result = importer.importFiles(List.of(file("first", SSH), file("second", "bad\n" + UFW)));
        assertEquals(0, result.savedCount());
        assertEquals(1, result.invalidCount());
        assertFalse(result.saveError().orElseThrow().message().contains("synthetic database detail"));
        assertTrue(repository.findAll().isEmpty());
    }

    @Test
    void importsAndReadsTenThousandEventsWithoutDuplicatesOnRetry() throws IOException {
        Path file = file("large", (SSH + "\n").repeat(10_000));
        ImportResult result = importer.importFiles(List.of(file));
        assertEquals(10_000, result.savedCount());
        assertTrue(result.issues().isEmpty());
        List<Event> history = repository.findEvents(new EventQuery());
        assertEquals(10_000, history.size());
        Set<String> ids = history.stream().map(event -> event.id().toString()).collect(Collectors.toSet());
        assertEquals(10_000, ids.size());
        assertEquals(0, importer.importFiles(List.of(file)).savedCount());
        assertEquals(history, repository.findEvents(new EventQuery()));
    }
}
