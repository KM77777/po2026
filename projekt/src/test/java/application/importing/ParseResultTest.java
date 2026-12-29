package application.importing;

import domain.Event;
import domain.EventKind;
import domain.IpAddress;
import domain.LoginOutcome;
import java.time.Instant;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ParseResultTest {
    private final ImportIssue invalidRecord = new ImportIssue(1, OptionalLong.of(3), ImportIssueKind.INVALID_RECORD);
    private final ImportIssue readFailure = new ImportIssue(1, OptionalLong.empty(), ImportIssueKind.FILE_READ_FAILURE);

    @Test
    void parsedContainsOnlyNormalizedEvent() {
        Event event = new Event(UUID.randomUUID(), EventKind.LOGIN, "sshd",
                Optional.of(Instant.parse("2026-12-29T10:00:00Z")), Optional.empty(),
                Optional.of(LoginOutcome.SUCCESS), Optional.of(IpAddress.parse("192.0.2.10")),
                Optional.empty(), OptionalInt.empty());

        ParseResult result = ParseResult.parsed(event);

        assertEquals(ParseStatus.PARSED, result.status());
        assertEquals(Optional.of(event), result.event());
        assertTrue(result.issue().isEmpty());
        assertFalse(result.toString().contains("192.0.2.10"));
    }

    @Test
    void invalidContainsOnlyRecordIssue() {
        ParseResult result = ParseResult.invalid(invalidRecord);

        assertEquals(ParseStatus.INVALID_RECORD, result.status());
        assertTrue(result.event().isEmpty());
        assertEquals(Optional.of(invalidRecord), result.issue());
    }

    @Test
    void endOfInputHasNoPayload() {
        ParseResult result = ParseResult.endOfInput();

        assertEquals(ParseStatus.END_OF_INPUT, result.status());
        assertTrue(result.event().isEmpty());
        assertTrue(result.issue().isEmpty());
    }

    @Test
    void readFailureContainsOnlyFileReadIssue() {
        ParseResult result = ParseResult.readFailure(readFailure);

        assertEquals(ParseStatus.READ_FAILURE, result.status());
        assertTrue(result.event().isEmpty());
        assertEquals(Optional.of(readFailure), result.issue());
    }

    @Test
    void rejectsMissingPayloads() {
        assertThrows(NullPointerException.class, () -> ParseResult.parsed(null));
        assertThrows(NullPointerException.class, () -> ParseResult.invalid(null));
        assertThrows(NullPointerException.class, () -> ParseResult.readFailure(null));
    }

    @Test
    void recordAndReadFailuresAreNotInterchangeable() {
        assertThrows(IllegalArgumentException.class, () -> ParseResult.invalid(readFailure));
        assertThrows(IllegalArgumentException.class, () -> ParseResult.readFailure(invalidRecord));
    }

    @Test
    void unsupportedFileFormatIsNotAParserResult() {
        ImportIssue unsupported = new ImportIssue(1, OptionalLong.empty(), ImportIssueKind.UNSUPPORTED_FORMAT);

        assertThrows(IllegalArgumentException.class, () -> ParseResult.invalid(unsupported));
        assertThrows(IllegalArgumentException.class, () -> ParseResult.readFailure(unsupported));
    }
}
