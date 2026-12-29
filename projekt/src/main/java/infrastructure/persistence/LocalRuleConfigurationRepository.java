package infrastructure.persistence;

import application.configuration.RuleConfigurationPolicy;
import application.configuration.ValidatedRuleSettings;
import application.repository.RuleConfigurationRepository;
import domain.BlockedIpParameters;
import domain.IpAddress;
import domain.RuleConfiguration;
import domain.RuleId;
import domain.RuleParameters;
import domain.Severity;
import domain.WindowParameters;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** Jeden wiersz na regułę, wymiana całego zestawu w transakcji. */
public final class LocalRuleConfigurationRepository implements RuleConfigurationRepository {
    private static final String SCHEMA = """
            CREATE TABLE IF NOT EXISTS rule_configurations (
                rule_id TEXT PRIMARY KEY NOT NULL,
                enabled INTEGER NOT NULL CHECK (enabled IN (0, 1)),
                severity TEXT NOT NULL,
                threshold INTEGER,
                window_seconds INTEGER,
                addresses TEXT,
                CHECK ((addresses IS NULL AND threshold IS NOT NULL AND window_seconds IS NOT NULL
                        AND threshold BETWEEN 2 AND 1000 AND window_seconds BETWEEN 1 AND 3600)
                    OR (addresses IS NOT NULL AND threshold IS NULL AND window_seconds IS NULL))
            ) STRICT
            """;
    private static final String INSERT = """
            INSERT INTO rule_configurations (rule_id, enabled, severity, threshold, window_seconds, addresses)
            VALUES (?, ?, ?, ?, ?, ?)
            """;
    private final SqliteDatabase database;

    public LocalRuleConfigurationRepository() {
        this(SqliteDatabase.DEFAULT_FILE);
    }

    public LocalRuleConfigurationRepository(Path file) {
        database = new SqliteDatabase(file);
        database.initialize(SCHEMA);
    }

    @Override
    public Optional<List<RuleConfiguration>> loadAll() {
        return database.transaction("Nie udało się odczytać konfiguracji reguł.", connection -> {
            List<RuleConfiguration> rules = new ArrayList<>();
            String sql = """
                    SELECT rule_id, enabled, severity, threshold, window_seconds, addresses
                    FROM rule_configurations ORDER BY rowid
                    """;
            try (PreparedStatement query = connection.prepareStatement(sql);
                 ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    rules.add(read(rows));
                }
            }
            if (rules.isEmpty()) {
                return Optional.empty();
            }
            if (!RuleConfigurationPolicy.hasExpectedRules(rules)) {
                throw new SQLException("Incomplete or incompatible configuration");
            }
            return Optional.of(List.copyOf(rules));
        });
    }

    @Override
    public Optional<List<RuleConfiguration>> loadActiveConfigurations() {
        return loadAll().map(rules -> rules.stream().filter(RuleConfiguration::enabled).toList());
    }

    @Override
    public void saveAll(ValidatedRuleSettings settings) {
        Objects.requireNonNull(settings, "settings");
        database.transaction("Nie udało się zapisać konfiguracji reguł.", connection -> {
            try (PreparedStatement clear = connection.prepareStatement("DELETE FROM rule_configurations");
                 PreparedStatement insert = connection.prepareStatement(INSERT)) {
                clear.executeUpdate();
                for (RuleConfiguration rule : settings.configurations()) {
                    bind(insert, rule);
                    if (insert.executeUpdate() != 1) {
                        throw new SQLException("Rule was not stored");
                    }
                }
            }
            return null;
        });
    }

    private static void bind(PreparedStatement insert, RuleConfiguration rule) throws SQLException {
        insert.setString(1, rule.ruleId().value());
        insert.setBoolean(2, rule.enabled());
        insert.setString(3, rule.severity().name());
        switch (rule.parameters()) {
            case WindowParameters window -> {
                insert.setInt(4, window.threshold());
                insert.setLong(5, window.window().toSeconds());
                insert.setNull(6, Types.VARCHAR);
            }
            case BlockedIpParameters blocked -> {
                insert.setNull(4, Types.INTEGER);
                insert.setNull(5, Types.INTEGER);
                insert.setString(6, blocked.addresses().stream().map(IpAddress::value).sorted()
                        .collect(Collectors.joining(",")));
            }
        }
    }

    private static RuleConfiguration read(ResultSet row) throws SQLException {
        try {
            boolean enabled = switch (row.getString("enabled")) {
                case "0" -> false;
                case "1" -> true;
                default -> throw new SQLException("Invalid stored activity");
            };
            RuleParameters parameters;
            String text = row.getString("addresses");
            if (text == null) {
                parameters = new WindowParameters(Integer.parseInt(row.getString("threshold")),
                        Duration.ofSeconds(row.getLong("window_seconds")));
            } else {
                if (row.getObject("threshold") != null || row.getObject("window_seconds") != null) {
                    throw new SQLException("Inconsistent stored parameters");
                }
                Set<IpAddress> addresses = new HashSet<>();
                if (!text.isEmpty()) {
                    for (String token : text.split(",", -1)) {
                        if (!addresses.add(IpAddress.parse(token))) {
                            throw new SQLException("Duplicate stored address");
                        }
                    }
                }
                parameters = new BlockedIpParameters(addresses);
            }
            return new RuleConfiguration(new RuleId(row.getString("rule_id")), enabled,
                    Severity.valueOf(row.getString("severity")), parameters);
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw new SQLException("Invalid stored configuration");
        }
    }
}
