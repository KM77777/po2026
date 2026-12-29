package application.importing;

import application.repository.EventRepository;
import application.repository.RepositoryException;
import domain.Event;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/** Koordynuje jeden import. Tylko pliki odczytane do końca trafiają do wspólnej transakcji. */
public final class LogImporter {
    private final LogFileReader reader;
    private final List<LogParser> parsers;
    private final EventRepository events;

    public LogImporter(EventRepository events) {
        this(new LogFileReader(), List.of(new SystemLogParser(), new NetworkLogParser()), events);
    }

    /** Kolejność strategii rozstrzyga remis przy rozpoznaniu tego samego wiersza. */
    public LogImporter(LogFileReader reader, List<LogParser> parsers, EventRepository events) {
        this.reader = Objects.requireNonNull(reader, "reader");
        this.parsers = List.copyOf(parsers);
        if (this.parsers.isEmpty()) {
            throw new IllegalArgumentException("At least one parser is required");
        }
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Pusta lista oznacza brak pracy. Błędy plików i zapisu trafiają do wyniku.
     * Nieoczekiwany wyjątek przerywa operację i jest przekazywany klientowi.
     */
    public ImportResult importFiles(List<Path> files) {
        List<Path> paths = List.copyOf(files);
        List<ImportIssue> issues = new ArrayList<>();
        List<ImportRecord> batch = new ArrayList<>();
        for (int index = 0; index < paths.size(); index++) {
            int number = index + 1;
            try {
                batch.addAll(readFile(paths.get(index), number, issues));
            } catch (IOException ex) {
                issues.add(new ImportIssue(number, OptionalLong.empty(), ImportIssueKind.FILE_READ_FAILURE));
            }
        }

        int invalid = ImportResult.countInvalid(issues);
        try {
            int saved = batch.isEmpty() ? 0 : events.saveBatch(List.copyOf(batch));
            return new ImportResult(saved, invalid, issues, Optional.empty());
        } catch (RepositoryException ex) {
            return new ImportResult(0, invalid, issues, Optional.of(ex.error()));
        }
    }

    private List<ImportRecord> readFile(Path file, int number, List<ImportIssue> issues) throws IOException {
        try (LogSource source = reader.open(file, number)) {
            boolean hasLines = false;
            Optional<String> sample;
            while ((sample = source.nextSampleLine()).isPresent()) {
                hasLines = true;
                for (LogParser parser : parsers) {
                    if (parser.matches(sample.get())) {
                        return parseFile(source, parser, issues);
                    }
                }
            }
            if (hasLines) {
                issues.add(new ImportIssue(number, OptionalLong.empty(), ImportIssueKind.UNSUPPORTED_FORMAT));
            }
            return List.of();
        }
    }

    private List<ImportRecord> parseFile(LogSource source, LogParser parser, List<ImportIssue> issues) {
        record PositionedEvent(Event event, long line) {}

        List<PositionedEvent> pending = new ArrayList<>();
        while (true) {
            ParseResult result = parser.parseAndNormalizeNext(source);
            switch (result.status()) {
                case PARSED -> pending.add(new PositionedEvent(result.event().orElseThrow(), source.lineNumber()));
                case INVALID_RECORD -> issues.add(result.issue().orElseThrow());
                case READ_FAILURE -> {
                    issues.add(result.issue().orElseThrow());
                    return List.of();
                }
                case END_OF_INPUT -> {
                    String digest = source.fileSha256();
                    return pending.stream().map(item -> new ImportRecord(item.event(), digest, item.line())).toList();
                }
            }
        }
    }
}
