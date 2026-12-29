package application.importing;

import java.util.Objects;
import java.util.OptionalLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Bezpieczna diagnostyka importu. Źródło identyfikuje plik według kolejności
 * w partii (np. {@code file-1}), a komunikat pochodzi z {@link ImportIssueKind}.
 * Numer fizycznego wiersza liczymy od 1. Jest wymagany dla błędnego rekordu,
 * opcjonalny przy awarii odczytu i nie dotyczy nieobsługiwanego formatu pliku.
 * Konstruktory odrzucają {@code null} przez {@link NullPointerException},
 * a niepoprawne wartości przez {@link IllegalArgumentException}.
 */
public record ImportIssue(
        String source,
        OptionalLong recordNumber,
        ImportIssueKind kind,
        String message
) {
    private static final Pattern FILE_LABEL = Pattern.compile("file-([1-9][0-9]{0,9})");

    /** Tworzy etykietę z numeru pliku w partii (od 1) i dobiera komunikat do rodzaju problemu. */
    public ImportIssue(int fileNumber, OptionalLong recordNumber, ImportIssueKind kind) {
        this("file-" + fileNumber, recordNumber, kind, Objects.requireNonNull(kind, "kind").message());
    }

    public ImportIssue {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(recordNumber, "recordNumber");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(message, "message");

        Matcher label = FILE_LABEL.matcher(source);
        if (!label.matches() || Long.parseLong(label.group(1)) > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Expected a numbered file label");
        }
        if (!kind.message().equals(message)) {
            throw new IllegalArgumentException("Expected the standard message for this issue kind");
        }
        if (recordNumber.isPresent() && recordNumber.getAsLong() < 1) {
            throw new IllegalArgumentException("Record numbers start at 1");
        }
        if (kind == ImportIssueKind.INVALID_RECORD && recordNumber.isEmpty()) {
            throw new IllegalArgumentException("An invalid record requires a record number");
        }
        if (kind == ImportIssueKind.UNSUPPORTED_FORMAT && recordNumber.isPresent()) {
            throw new IllegalArgumentException("Unsupported format applies to the whole file");
        }
    }
}
