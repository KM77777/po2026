package application.importing;

import application.alerts.RelatedEventsResult;
import application.execution.OperationError;
import application.history.EventQuery;
import application.repository.EventRepository;
import application.repository.RepositoryException;
import domain.Event;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class LogImporterTest {
    private static final String SSH = "2026-01-01T10:00:00Z host sshd[1]: Accepted password for demo from 192.0.2.1 port 22 ssh2";
    private static final String UFW = "2026-01-01T10:00:00Z host kernel: [UFW BLOCK] SRC=192.0.2.1 DST=192.0.2.2 PROTO=TCP SPT=1 DPT=2";
    @TempDir Path directory;
    private final RecordingRepository events = new RecordingRepository();
    private final LogImporter importer = new LogImporter(events);

    private Path file(String name, String content) throws IOException {
        return Files.writeString(directory.resolve(name), content);
    }

    @Test
    void replaysEarlierLinesAndKeepsFirstRecognizedFormat() throws IOException {
        Path ssh = file("first", "\nbad\n" + SSH + "\n" + UFW + "\n" + SSH);
        Path ufw = file("second", UFW);
        events.inserted = 2;
        ImportResult result = importer.importFiles(List.of(ssh, ufw));

        assertEquals(1, events.calls);
        assertEquals(2, result.savedCount());
        assertEquals(3, result.invalidCount());
        assertEquals(List.of(1L, 2L, 4L), result.recordErrors().stream()
                .map(issue -> issue.recordNumber().orElseThrow()).toList());
        assertEquals(List.of(3L, 5L, 1L), events.batch.stream().map(ImportRecord::lineNumber).toList());
        assertEquals(events.batch.get(0).fileSha256(), events.batch.get(1).fileSha256());
        assertNotEquals(events.batch.get(0).fileSha256(), events.batch.get(2).fileSha256());
        assertTrue(result.saveError().isEmpty());
    }

    @Test
    void semanticErrorsBeforeFirstMatchDoNotSelectTheWrongStrategy() throws IOException {
        Path mixed = file("mixed", SSH.replace("port 22", "port 0") + "\n" + UFW + "\n" + SSH);
        ImportResult result = importer.importFiles(List.of(mixed));

        assertEquals(2, result.invalidCount());
        assertEquals(1, events.batch.size());
        assertEquals(2, events.batch.getFirst().lineNumber());
        assertEquals("ufw", events.batch.getFirst().event().logSource());
    }

    @Test
    void emptyMissingAndUnsupportedFilesDoNotCauseSave() throws IOException {
        ImportResult result = importer.importFiles(List.of(file("empty", ""), directory.resolve("missing"),
                file("unknown", "\nunknown"), Files.write(directory.resolve("broken"), new byte[]{(byte) 0xff})));
        assertEquals(0, result.savedCount());
        assertEquals(0, result.invalidCount());
        assertEquals(List.of(
                new ImportIssue(2, OptionalLong.empty(), ImportIssueKind.FILE_READ_FAILURE),
                new ImportIssue(3, OptionalLong.empty(), ImportIssueKind.UNSUPPORTED_FORMAT),
                new ImportIssue(4, OptionalLong.empty(), ImportIssueKind.FILE_READ_FAILURE)), result.issues());
        assertTrue(importer.importFiles(List.of()).issues().isEmpty());
        assertEquals(0, events.calls);
    }

    @Test
    void discardsPartialFileButRetainsPreviousErrorsAndContinues() throws IOException {
        LogParser interrupted = new LogParser() {
            private final LogParser ssh = new SystemLogParser();

            public boolean matches(String sample) {
                return ssh.matches(sample);
            }

            public ParseResult parseAndNormalizeNext(LogSource source) {
                if (source.lineNumber() == 2) {
                    return ParseResult.readFailure(new ImportIssue(source.fileNumber(), OptionalLong.empty(),
                            ImportIssueKind.FILE_READ_FAILURE));
                }
                return ssh.parseAndNormalizeNext(source);
            }
        };
        LogImporter subject = new LogImporter(new LogFileReader(), List.of(interrupted, new NetworkLogParser()), events);
        ImportResult result = subject.importFiles(List.of(file("one", SSH + "\nbad\n" + SSH), file("two", UFW)));
        assertEquals(1, result.invalidCount());
        assertEquals(ImportIssueKind.FILE_READ_FAILURE, result.issues().get(1).kind());
        assertEquals(1, events.batch.size());
        assertEquals("ufw", events.batch.getFirst().event().logSource());
    }

    @Test
    void saveFailureKeepsDiagnosticsAndReportsZero() throws IOException {
        events.error = new OperationError("Nie udało się zapisać zdarzeń.");
        ImportResult result = importer.importFiles(List.of(file("one", SSH + "\nbad")));
        assertEquals(1, events.calls);
        assertEquals(0, result.savedCount());
        assertEquals(1, result.invalidCount());
        assertEquals(Optional.of(events.error), result.saveError());
    }

    @Test
    void unexpectedFailureClosesSourceAndSkipsSave() throws IOException {
        class BrokenParser implements LogParser {
            private LogSource opened;

            public boolean matches(String sample) {
                return true;
            }

            public ParseResult parseAndNormalizeNext(LogSource source) {
                opened = source;
                throw new IllegalStateException();
            }
        }
        BrokenParser parser = new BrokenParser();
        LogImporter subject = new LogImporter(new LogFileReader(), List.of(parser), events);
        Path path = file("one", SSH);
        assertThrows(IllegalStateException.class, () -> subject.importFiles(List.of(path)));
        assertThrows(IOException.class, parser.opened::readNextLine);
        assertEquals(0, events.calls);
    }

    @Test
    void requiresStrategiesAndValidInput() {
        assertThrows(IllegalArgumentException.class, () -> new LogImporter(new LogFileReader(), List.of(), events));
        assertThrows(NullPointerException.class, () -> new LogImporter(null));
        assertThrows(NullPointerException.class, () -> importer.importFiles(null));
    }

    private static final class RecordingRepository implements EventRepository {
        private List<ImportRecord> batch;
        private int calls;
        private int inserted = 1;
        private OperationError error;

        public int saveBatch(List<ImportRecord> records) {
            calls++;
            batch = records;
            if (error != null) {
                throw new RepositoryException(error);
            }
            return inserted;
        }

        public List<Event> findAll() { throw new AssertionError(); }
        public List<Event> findEvents(EventQuery query) { throw new AssertionError(); }
        public RelatedEventsResult findByIds(Set<UUID> ids) { throw new AssertionError(); }
        public Optional<Event> findById(UUID id) { throw new AssertionError(); }
    }
}
