package application.importing;

import java.util.OptionalLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static application.importing.ImportIssueKind.*;
import static org.junit.jupiter.api.Assertions.*;

class ImportIssueTest {
    private final OptionalLong firstLine = OptionalLong.of(1);

    @Test
    void invalidRecordIdentifiesFileAndFirstPhysicalLine() {
        ImportIssue issue = new ImportIssue(2, firstLine, INVALID_RECORD);

        assertEquals("file-2", issue.source());
        assertEquals(firstLine, issue.recordNumber());
        assertEquals(INVALID_RECORD, issue.kind());
        assertEquals("Niepoprawny rekord.", issue.message());
        assertEquals(issue, new ImportIssue("file-2", firstLine, INVALID_RECORD, issue.message()));
    }

    @Test
    void readFailurePreservesPositionWhenKnown() {
        OptionalLong position = OptionalLong.of(Long.MAX_VALUE);
        ImportIssue issue = new ImportIssue(1, position, FILE_READ_FAILURE);

        assertEquals(position, issue.recordNumber());
        assertEquals("Nie udało się odczytać pliku.", issue.message());
        assertTrue(new ImportIssue(1, OptionalLong.empty(), FILE_READ_FAILURE).recordNumber().isEmpty());
    }

    @Test
    void unsupportedFormatAppliesToWholeFile() {
        ImportIssue issue = new ImportIssue(1, OptionalLong.empty(), UNSUPPORTED_FORMAT);

        assertEquals("Nieobsługiwany format pliku.", issue.message());
        assertTrue(issue.recordNumber().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> new ImportIssue(1, firstLine, UNSUPPORTED_FORMAT));
    }

    @Test
    void invalidRecordRequiresPosition() {
        assertThrows(IllegalArgumentException.class, () -> new ImportIssue(1, OptionalLong.empty(), INVALID_RECORD));
    }

    @ParameterizedTest
    @ValueSource(longs = {Long.MIN_VALUE, -1, 0})
    void rejectsNonPositiveRecordNumbers(long number) {
        OptionalLong position = OptionalLong.of(number);
        assertThrows(IllegalArgumentException.class, () -> new ImportIssue(1, position, INVALID_RECORD));
        assertThrows(IllegalArgumentException.class, () -> new ImportIssue(1, position, FILE_READ_FAILURE));
    }

    @ParameterizedTest
    @ValueSource(ints = {Integer.MIN_VALUE, -1, 0})
    void rejectsNonPositiveFileNumbers(int number) {
        assertThrows(IllegalArgumentException.class, () -> new ImportIssue(number, firstLine, INVALID_RECORD));
    }

    @Test
    void bothConstructorsUseTheSameFileNumberRange() {
        ImportIssue last = new ImportIssue(Integer.MAX_VALUE, firstLine, INVALID_RECORD);
        assertEquals("file-2147483647", last.source());
        assertThrows(IllegalArgumentException.class,
                () -> new ImportIssue("file-2147483648", firstLine, INVALID_RECORD, last.message()));
    }

    @Test
    void rejectsNullComponentsAndMissingOptionalContainer() {
        String message = INVALID_RECORD.message();
        assertThrows(NullPointerException.class, () -> new ImportIssue(null, firstLine, INVALID_RECORD, message));
        assertThrows(NullPointerException.class, () -> new ImportIssue("file-1", null, INVALID_RECORD, message));
        assertThrows(NullPointerException.class, () -> new ImportIssue("file-1", firstLine, null, message));
        assertThrows(NullPointerException.class, () -> new ImportIssue("file-1", firstLine, INVALID_RECORD, null));
        assertThrows(NullPointerException.class, () -> new ImportIssue(1, firstLine, null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "file-0", "file-01", "file-1\n", "file-1\r\nfile-2", "file-12345678901234567890"})
    void rejectsMalformedLabels(String label) {
        assertThrows(IllegalArgumentException.class,
                () -> new ImportIssue(label, firstLine, INVALID_RECORD, INVALID_RECORD.message()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "Nie udało się odczytać pliku."})
    void rejectsBlankOrMismatchedMessage(String message) {
        assertThrows(IllegalArgumentException.class, () -> new ImportIssue("file-1", firstLine, INVALID_RECORD, message));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/home/test-user/auth.log", "sshd[42]: Failed password for test-user", "token=synthetic"})
    void rejectsUntrustedTextWithoutEchoingIt(String text) {
        IllegalArgumentException sourceError = assertThrows(IllegalArgumentException.class,
                () -> new ImportIssue(text, firstLine, INVALID_RECORD, INVALID_RECORD.message()));
        IllegalArgumentException messageError = assertThrows(IllegalArgumentException.class,
                () -> new ImportIssue("file-1", firstLine, INVALID_RECORD, text));

        assertFalse(sourceError.toString().contains(text));
        assertFalse(messageError.toString().contains(text));
    }
}
