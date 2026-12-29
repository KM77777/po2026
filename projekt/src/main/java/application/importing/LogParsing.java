package application.importing;

import domain.Event;
import java.io.IOException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Wspólna składnia pól i mapowanie błędów obu strategii. */
final class LogParsing {
    static final String TOKEN = "[^\\p{IsWhite_Space}]++";
    static final String PREFIX = "(?<time>[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}"
            + "(?:\\.[0-9]{1,9})?(?:Z|[+-][0-9]{2}:[0-9]{2})) ++" + TOKEN + " ++";

    private final Pattern pattern;
    // Rozpoznanie sprawdza wszystkie pola. Dopiero parser tworzy zdarzenie z UUID.
    private final Function<Matcher, Supplier<Event>> normalize;

    LogParsing(String format, Function<Matcher, Supplier<Event>> normalize) {
        this.pattern = Pattern.compile(PREFIX + format);
        this.normalize = normalize;
    }

    static Instant time(Matcher fields) {
        return OffsetDateTime.parse(fields.group("time")).toInstant();
    }

    static int port(String digits) {
        int value = Integer.parseInt(digits);
        if (value < 1 || value > 65535) {
            throw new IllegalArgumentException("Invalid port");
        }
        return value;
    }

    boolean matches(String sample) {
        return parse(sample).isPresent();
    }

    ParseResult next(LogSource source) {
        Objects.requireNonNull(source, "source");
        Optional<String> line;
        try {
            line = source.readNextLine();
        } catch (IOException ex) {
            return ParseResult.readFailure(new ImportIssue(source.fileNumber(), OptionalLong.empty(),
                    ImportIssueKind.FILE_READ_FAILURE));
        }
        if (line.isEmpty()) {
            return ParseResult.endOfInput();
        }
        return parse(line.get()).map(factory -> ParseResult.parsed(factory.get())).orElseGet(() ->
                ParseResult.invalid(new ImportIssue(source.fileNumber(), OptionalLong.of(source.lineNumber()),
                        ImportIssueKind.INVALID_RECORD)));
    }

    private Optional<Supplier<Event>> parse(String line) {
        Matcher fields = pattern.matcher(line);
        if (!fields.matches()) {
            return Optional.empty();
        }
        try {
            return Optional.of(normalize.apply(fields));
        } catch (IllegalArgumentException | DateTimeParseException ex) {
            // Wyjątki konwersji mogą zawierać niezaufane dane wejściowe.
            return Optional.empty();
        }
    }
}
