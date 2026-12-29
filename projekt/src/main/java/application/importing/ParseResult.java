package application.importing;

import domain.Event;
import java.util.Objects;
import java.util.Optional;

/**
 * Niezmienny wynik jednego kroku parsera. Fabryki odrzucają {@code null}
 * przez {@link NullPointerException}, a niezgodny rodzaj problemu przez
 * {@link IllegalArgumentException}.
 */
public final class ParseResult {
    private final ParseStatus status;
    private final Optional<Event> event;
    private final Optional<ImportIssue> issue;

    private ParseResult(ParseStatus status, Optional<Event> event, Optional<ImportIssue> issue) {
        this.status = status;
        this.event = event;
        this.issue = issue;
    }

    /** Zwraca znormalizowane zdarzenie bez diagnostyki. */
    public static ParseResult parsed(Event event) {
        Objects.requireNonNull(event, "event");
        return new ParseResult(ParseStatus.PARSED, Optional.of(event), Optional.empty());
    }

    /** Przyjmuje tylko INVALID_RECORD. Po pominięciu rekordu można kontynuować odczyt. */
    public static ParseResult invalid(ImportIssue issue) {
        requireKind(issue, ImportIssueKind.INVALID_RECORD);
        return new ParseResult(ParseStatus.INVALID_RECORD, Optional.empty(), Optional.of(issue));
    }

    /** Sygnalizuje poprawne zakończenie odczytu bez zdarzenia i bez problemu. */
    public static ParseResult endOfInput() {
        return new ParseResult(ParseStatus.END_OF_INPUT, Optional.empty(), Optional.empty());
    }

    /** Przyjmuje tylko FILE_READ_FAILURE. Importer musi odrzucić zdarzenia z bieżącego pliku. */
    public static ParseResult readFailure(ImportIssue issue) {
        requireKind(issue, ImportIssueKind.FILE_READ_FAILURE);
        return new ParseResult(ParseStatus.READ_FAILURE, Optional.empty(), Optional.of(issue));
    }

    private static void requireKind(ImportIssue issue, ImportIssueKind expected) {
        Objects.requireNonNull(issue, "issue");
        if (issue.kind() != expected) {
            throw new IllegalArgumentException("Expected issue kind " + expected);
        }
    }

    public ParseStatus status() {
        return status;
    }

    /** Zdarzenie jest obecne wyłącznie dla PARSED. */
    public Optional<Event> event() {
        return event;
    }

    /** Problem jest obecny wyłącznie dla INVALID_RECORD i READ_FAILURE. */
    public Optional<ImportIssue> issue() {
        return issue;
    }
}
