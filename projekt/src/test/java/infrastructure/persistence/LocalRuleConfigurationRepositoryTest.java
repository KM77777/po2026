package infrastructure.persistence;

import application.configuration.ConfigurationDraft;
import application.configuration.RuleConfigurationPolicy;
import application.configuration.ValidatedRuleSettings;
import application.repository.RepositoryException;
import domain.RuleConfiguration;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static application.configuration.RuleConfigurationPolicy.*;
import static org.junit.jupiter.api.Assertions.*;

class LocalRuleConfigurationRepositoryTest {
    @TempDir Path directory;
    private Path file;
    private LocalRuleConfigurationRepository repository;
    private final RuleConfigurationPolicy policy = new RuleConfigurationPolicy();
    private final ConfigurationDraft draft = ConfigurationDraft.from(policy.createDefaults());

    @BeforeEach
    void open() {
        file = directory.resolve("ustawienia próbne.db");
        repository = new LocalRuleConfigurationRepository(file);
    }

    private ValidatedRuleSettings settings() {
        return policy.validate(draft).settings().orElseThrow();
    }

    private void execute(String sql) throws SQLException {
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + file);
             var statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    @Test
    void absenceAndAllDisabledAreDifferent() {
        assertTrue(repository.loadAll().isEmpty());
        assertTrue(repository.loadActiveConfigurations().isEmpty());
        for (RuleConfiguration rule : policy.createDefaults()) {
            draft.applyChanges(rule.ruleId(), Map.of("enabled", "false"));
        }
        repository.saveAll(settings());
        assertEquals(Optional.of(List.of()), repository.loadActiveConfigurations());
        assertEquals(settings().configurations(), repository.loadAll().orElseThrow());
    }

    @Test
    void reopensAndReplacesCompleteTypedSettings() {
        repository.saveAll(settings());
        assertEquals(policy.createDefaults(), repository.loadAll().orElseThrow());
        draft.applyChanges(FAILED_LOGIN, Map.of("threshold", "8", "windowSeconds", "240", "severity", "LOW"));
        draft.applyChanges(BLOCKED_IP, Map.of("addresses", "192.0.2.1,2001:db8::1"));
        draft.applyChanges(MULTIPLE_PORTS, Map.of("enabled", "false"));
        var changed = settings();
        repository.saveAll(changed);
        var reopened = new LocalRuleConfigurationRepository(file);
        assertEquals(changed.configurations(), reopened.loadAll().orElseThrow());
        assertEquals(changed.configurations().subList(0, 2), reopened.loadActiveConfigurations().orElseThrow());
        assertThrows(UnsupportedOperationException.class, reopened.loadAll().orElseThrow()::clear);
        draft.applyChanges(BLOCKED_IP, Map.of("addresses", ""));
        reopened.saveAll(settings());
        assertEquals(settings().configurations(), repository.loadAll().orElseThrow());
        assertThrows(NullPointerException.class, () -> repository.saveAll(null));
    }

    @Test
    void failureAfterDeletionAndFirstInsertRollsBack() throws SQLException {
        repository.saveAll(settings());
        execute("""
                CREATE TRIGGER reject_rule BEFORE INSERT ON rule_configurations
                WHEN NEW.rule_id = 'blocked-ip'
                BEGIN SELECT RAISE(ABORT, 'internal test detail'); END
                """);
        draft.applyChanges(FAILED_LOGIN, Map.of("severity", "LOW"));
        RepositoryException failure = assertThrows(RepositoryException.class, () -> repository.saveAll(settings()));
        assertFalse(failure.toString().contains("internal test detail"));
        assertEquals(policy.createDefaults(), repository.loadAll().orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {"DELETE FROM rule_configurations WHERE rule_id='multiple-ports'",
            "UPDATE rule_configurations SET severity='invalid'",
            "UPDATE rule_configurations SET addresses='bad' WHERE rule_id='blocked-ip'",
            "UPDATE rule_configurations SET addresses=NULL, threshold=5, window_seconds=60 WHERE rule_id='blocked-ip'",
            "UPDATE rule_configurations SET addresses='2001:db8::1,2001:db8::01' WHERE rule_id='blocked-ip'",
            "UPDATE rule_configurations SET rule_id='unknown' WHERE rule_id='failed-login'",
            "DROP TABLE rule_configurations"})
    void damagedConfigurationIsNeverAbsence(String sql) throws SQLException {
        repository.saveAll(settings());
        execute(sql);
        assertThrows(RepositoryException.class, repository::loadAll);
        assertThrows(RepositoryException.class, repository::loadActiveConfigurations);
    }

    @Test
    void refusesInvalidStoredActivityEvenWhenSqliteChecksWereBypassed() throws SQLException {
        repository.saveAll(settings());
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + file);
             var statement = connection.createStatement()) {
            statement.execute("PRAGMA ignore_check_constraints = ON");
            statement.executeUpdate("UPDATE rule_configurations SET enabled = 2");
        }
        assertThrows(RepositoryException.class, repository::loadActiveConfigurations);
    }
}
