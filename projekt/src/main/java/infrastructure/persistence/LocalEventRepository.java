package infrastructure.persistence;

import application.alerts.RelatedEventsResult;
import application.history.EventQuery;
import application.importing.ImportRecord;
import application.repository.EventRepository;
import domain.Event;
import domain.EventKind;
import domain.IpAddress;
import domain.LoginOutcome;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

/** Adapter SQLite. Każda operacja korzysta z własnego, krótkotrwałego połączenia. */
public final class LocalEventRepository implements EventRepository {
    private static final String SCHEMA = """
            CREATE TABLE IF NOT EXISTS events (
                id TEXT PRIMARY KEY NOT NULL,
                kind TEXT NOT NULL,
                log_source TEXT NOT NULL,
                occurred_at TEXT,
                description TEXT,
                login_outcome TEXT,
                source_ip TEXT,
                destination_ip TEXT,
                destination_port INTEGER CHECK (destination_port BETWEEN 1 AND 65535),
                file_sha256 TEXT NOT NULL CHECK (length(file_sha256) = 64 AND file_sha256 NOT GLOB '*[^0-9a-f]*'),
                line_number INTEGER NOT NULL CHECK (line_number > 0),
                UNIQUE (file_sha256, line_number)
            ) STRICT
            """;
    private static final String INSERT = """
            INSERT INTO events (id, kind, log_source, occurred_at, description, login_outcome,
                                source_ip, destination_ip, destination_port, file_sha256, line_number)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (file_sha256, line_number) DO NOTHING
            """;
    private static final String SELECT = """
            SELECT id, kind, log_source, occurred_at, description, login_outcome,
                   source_ip, destination_ip, destination_port FROM events
            """;
    private static final String READ_ERROR = "Nie udało się odczytać historii zdarzeń.";
    private final SqliteDatabase database;

    public LocalEventRepository() {
        this(SqliteDatabase.DEFAULT_FILE);
    }

    /** Inicjuje tabelę we wskazanym pliku. Błąd otwarcia lub inicjalizacji zgłasza RepositoryException. */
    public LocalEventRepository(Path file) {
        database = new SqliteDatabase(file);
        database.initialize(SCHEMA);
    }

    @Override
    public int saveBatch(List<ImportRecord> records) {
        List<ImportRecord> batch = List.copyOf(records);
        if (batch.isEmpty()) {
            return 0;
        }
        return database.transaction("Nie udało się zapisać zdarzeń.", connection -> {
            int inserted = 0;
            try (PreparedStatement statement = connection.prepareStatement(INSERT)) {
                for (ImportRecord record : batch) {
                    bind(statement, record);
                    inserted += statement.executeUpdate();
                }
            }
            return inserted;
        });
    }

    private static void bind(PreparedStatement statement, ImportRecord record) throws SQLException {
        Event event = record.event();
        statement.setString(1, event.id().toString());
        statement.setString(2, event.kind().name());
        statement.setString(3, event.logSource());
        statement.setString(4, event.occurredAt().map(Instant::toString).orElse(null));
        statement.setString(5, event.description().orElse(null));
        statement.setString(6, event.loginOutcome().map(LoginOutcome::name).orElse(null));
        statement.setString(7, event.sourceIp().map(IpAddress::value).orElse(null));
        statement.setString(8, event.destinationIp().map(IpAddress::value).orElse(null));
        if (event.destinationPort().isPresent()) {
            statement.setInt(9, event.destinationPort().getAsInt());
        } else {
            statement.setNull(9, Types.INTEGER);
        }
        statement.setString(10, record.fileSha256());
        statement.setLong(11, record.lineNumber());
    }

    @Override
    public List<Event> findAll() {
        return database.transaction(READ_ERROR, connection -> {
            List<Event> events = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(SELECT);
                 ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    events.add(read(rows));
                }
            }
            return List.copyOf(events);
        });
    }

    @Override
    public List<Event> findEvents(EventQuery query) {
        Objects.requireNonNull(query, "query");
        return findAll().stream().filter(query::matches).sorted(query.order()).toList();
    }

    @Override
    public Optional<Event> findById(UUID id) {
        return findByIds(Set.of(id)).found().stream().findFirst();
    }

    @Override
    public RelatedEventsResult findByIds(Set<UUID> ids) {
        Set<UUID> requested = Set.copyOf(ids);
        return database.transaction(READ_ERROR, connection -> {
            List<Event> found = new ArrayList<>();
            Set<UUID> missing = new HashSet<>();
            try (PreparedStatement statement = connection.prepareStatement(SELECT + " WHERE id = ?")) {
                for (UUID id : requested) {
                    statement.setString(1, id.toString());
                    try (ResultSet rows = statement.executeQuery()) {
                        if (rows.next()) {
                            found.add(read(rows));
                        } else {
                            missing.add(id);
                        }
                    }
                }
            }
            return new RelatedEventsResult(found, missing);
        });
    }

    private static Event read(ResultSet row) throws SQLException {
        try {
            int port = row.getInt("destination_port");
            OptionalInt destinationPort = row.wasNull() ? OptionalInt.empty() : OptionalInt.of(port);
            return new Event(UUID.fromString(row.getString("id")), EventKind.valueOf(row.getString("kind")),
                    row.getString("log_source"), Optional.ofNullable(row.getString("occurred_at")).map(Instant::parse),
                    Optional.ofNullable(row.getString("description")),
                    Optional.ofNullable(row.getString("login_outcome")).map(LoginOutcome::valueOf),
                    Optional.ofNullable(row.getString("source_ip")).map(IpAddress::parse),
                    Optional.ofNullable(row.getString("destination_ip")).map(IpAddress::parse), destinationPort);
        } catch (IllegalArgumentException | DateTimeParseException | NullPointerException ex) {
            throw new SQLException("Invalid stored event");
        }
    }
}
