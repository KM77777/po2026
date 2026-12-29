package infrastructure.persistence;

import application.alerts.AlertBatchResult;
import application.alerts.AlertCriteria;
import application.alerts.ReviewResult;
import application.repository.AlertRepository;
import domain.Alert;
import domain.AlertStatus;
import domain.DetectionKey;
import domain.IpAddress;
import domain.RuleId;
import domain.Severity;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Alerty i ich powiązania zapisuje w tej samej transakcji. */
public final class LocalAlertRepository implements AlertRepository {
    private static final String ALERTS = """
            CREATE TABLE IF NOT EXISTS alerts (
                id TEXT PRIMARY KEY NOT NULL,
                rule_id TEXT NOT NULL,
                event_ids TEXT NOT NULL CHECK (length(event_ids) > 0),
                threat_name TEXT NOT NULL,
                description TEXT NOT NULL,
                detected_at TEXT NOT NULL,
                severity TEXT NOT NULL,
                source_ip TEXT,
                status TEXT NOT NULL CHECK (status IN ('UNREVIEWED', 'REVIEWED')),
                UNIQUE (rule_id, event_ids)
            ) STRICT
            """;
    // ID zdarzeń zachowujemy także wtedy, gdy historia nie zawiera już tych zdarzeń.
    private static final String LINKS = """
            CREATE TABLE IF NOT EXISTS alert_events (
                alert_id TEXT NOT NULL REFERENCES alerts(id),
                event_id TEXT NOT NULL,
                PRIMARY KEY (alert_id, event_id)
            ) STRICT
            """;
    private static final String INSERT = """
            INSERT INTO alerts (id, rule_id, event_ids, threat_name, description, detected_at, severity, source_ip, status)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (rule_id, event_ids) DO NOTHING
            """;
    private static final String SELECT = """
            SELECT a.id, a.rule_id, a.event_ids, a.threat_name, a.description, a.detected_at,
                   a.severity, a.source_ip, a.status,
                   (SELECT group_concat(event_id, ',' ORDER BY event_id)
                    FROM alert_events WHERE alert_id = a.id) AS linked_ids
            FROM alerts a
            """;
    private static final String READ_ERROR = "Nie udało się odczytać alertów.";
    private final SqliteDatabase database;

    public LocalAlertRepository() {
        this(SqliteDatabase.DEFAULT_FILE);
    }

    public LocalAlertRepository(Path file) {
        database = new SqliteDatabase(file);
        database.initialize(ALERTS, LINKS);
    }

    private static String serialize(DetectionKey key) {
        return key.eventIds().stream().map(UUID::toString).collect(Collectors.joining(","));
    }

    @Override
    public Set<DetectionKey> findExistingKeys(Set<DetectionKey> keys) {
        Set<DetectionKey> requested = Set.copyOf(keys);
        return database.transaction(READ_ERROR, connection -> {
            Set<DetectionKey> existing = new HashSet<>();
            String sql = "SELECT 1 FROM alerts WHERE rule_id = ? AND event_ids = ?";
            try (PreparedStatement query = connection.prepareStatement(sql)) {
                for (DetectionKey key : requested) {
                    query.setString(1, key.ruleId().value());
                    query.setString(2, serialize(key));
                    try (ResultSet rows = query.executeQuery()) {
                        if (rows.next()) {
                            existing.add(key);
                        }
                    }
                }
            }
            return Set.copyOf(existing);
        });
    }

    @Override
    public AlertBatchResult saveNewBatch(List<Alert> alerts) {
        List<Alert> batch = List.copyOf(alerts);
        return database.transaction("Nie udało się zapisać alertów.", connection -> {
            int saved = 0;
            String linkSql = "INSERT INTO alert_events (alert_id, event_id) VALUES (?, ?)";
            try (PreparedStatement insert = connection.prepareStatement(INSERT);
                 PreparedStatement link = connection.prepareStatement(linkSql)) {
                for (Alert alert : batch) {
                    bind(insert, alert);
                    if (insert.executeUpdate() == 0) {
                        continue;
                    }
                    link.setString(1, alert.id().toString());
                    for (UUID eventId : alert.key().eventIds()) {
                        link.setString(2, eventId.toString());
                        if (link.executeUpdate() != 1) {
                            throw new SQLException("Alert link was not stored");
                        }
                    }
                    saved++;
                }
            }
            return new AlertBatchResult(saved, batch.size() - saved);
        });
    }

    private static void bind(PreparedStatement insert, Alert alert) throws SQLException {
        insert.setString(1, alert.id().toString());
        insert.setString(2, alert.key().ruleId().value());
        insert.setString(3, serialize(alert.key()));
        insert.setString(4, alert.threatName());
        insert.setString(5, alert.description());
        insert.setString(6, alert.detectedAt().toString());
        insert.setString(7, alert.severity().name());
        insert.setString(8, alert.sourceIp().map(IpAddress::value).orElse(null));
        insert.setString(9, alert.status().name());
    }

    @Override
    public List<Alert> findAlerts(AlertCriteria criteria) {
        Objects.requireNonNull(criteria, "criteria");
        return database.transaction(READ_ERROR, connection -> {
            List<Alert> matches = new ArrayList<>();
            try (PreparedStatement query = connection.prepareStatement(SELECT);
                 ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    Alert alert = read(rows);
                    if (criteria.matches(alert)) {
                        matches.add(alert);
                    }
                }
            }
            return List.copyOf(matches);
        });
    }

    @Override
    public Optional<Alert> findById(UUID id) {
        Objects.requireNonNull(id, "id");
        return database.transaction(READ_ERROR, connection -> findById(connection, id));
    }

    private static Optional<Alert> findById(Connection connection, UUID id) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement(SELECT + " WHERE a.id = ?")) {
            query.setString(1, id.toString());
            try (ResultSet rows = query.executeQuery()) {
                return rows.next() ? Optional.of(read(rows)) : Optional.empty();
            }
        }
    }

    @Override
    public ReviewResult markAsReviewed(UUID id) {
        Objects.requireNonNull(id, "id");
        return database.transaction("Nie udało się zmienić statusu alertu.", connection -> {
            String sql = "UPDATE alerts SET status = 'REVIEWED' WHERE id = ? AND status = 'UNREVIEWED'";
            int changed;
            try (PreparedStatement update = connection.prepareStatement(sql)) {
                update.setString(1, id.toString());
                changed = update.executeUpdate();
            }
            Optional<Alert> stored = findById(connection, id);
            if (stored.isEmpty() && changed == 0) {
                return ReviewResult.notFound();
            }
            if (stored.isEmpty() || stored.get().status() != AlertStatus.REVIEWED) {
                throw new SQLException("Review was not confirmed");
            }
            return changed == 1 ? ReviewResult.updated(stored.get()) : ReviewResult.alreadyReviewed();
        });
    }

    private static Alert read(ResultSet row) throws SQLException {
        try {
            String ids = row.getString("event_ids");
            if (!ids.equals(row.getString("linked_ids"))) {
                throw new SQLException("Inconsistent alert links");
            }
            List<UUID> eventIds = Arrays.stream(ids.split(",", -1)).map(UUID::fromString).toList();
            DetectionKey key = DetectionKey.of(new RuleId(row.getString("rule_id")), eventIds);
            if (!serialize(key).equals(ids)) {
                throw new SQLException("Non-canonical detection key");
            }
            return new Alert(UUID.fromString(row.getString("id")), key, row.getString("threat_name"),
                    row.getString("description"), Instant.parse(row.getString("detected_at")),
                    Severity.valueOf(row.getString("severity")),
                    Optional.ofNullable(row.getString("source_ip")).map(IpAddress::parse),
                    AlertStatus.valueOf(row.getString("status")));
        } catch (IllegalArgumentException | DateTimeParseException | NullPointerException ex) {
            throw new SQLException("Invalid stored alert");
        }
    }
}
