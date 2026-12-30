package application.analysis;

import application.alerts.AlertBatchResult;
import application.alerts.AlertCriteria;
import application.alerts.RelatedEventsResult;
import application.alerts.ReviewResult;
import application.configuration.RuleConfigurationPolicy;
import application.configuration.ValidatedRuleSettings;
import application.execution.OperationError;
import application.history.EventQuery;
import application.importing.ImportRecord;
import application.repository.AlertRepository;
import application.repository.EventRepository;
import application.repository.RepositoryException;
import application.repository.RuleConfigurationRepository;
import domain.Alert;
import domain.AlertStatus;
import domain.Detection;
import domain.DetectionKey;
import domain.Event;
import domain.EventKind;
import domain.RuleConfiguration;
import domain.RuleId;
import domain.Severity;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static application.analysis.AnalysisOutcome.*;
import static application.configuration.RuleConfigurationPolicy.*;
import static org.junit.jupiter.api.Assertions.*;

class DetectionEngineTest {
    private static final Clock FIXED = Clock.fixed(Instant.parse("2026-12-30T12:00:00Z"), ZoneOffset.UTC);
    private static final String UNSAFE = "SQL synthetic-log-content";
    private final RuleConfigurationPolicy policy = new RuleConfigurationPolicy();
    private final List<RuleConfiguration> defaults = policy.createDefaults();
    private final List<String> calls = new ArrayList<>();
    private final Configurations configurations = new Configurations();
    private final Events events = new Events();
    private final Alerts alerts = new Alerts();
    private final Rule login = new Rule(FAILED_LOGIN);
    private final Rule blocked = new Rule(BLOCKED_IP);
    private final Rule ports = new Rule(MULTIPLE_PORTS);
    private final List<Rule> rules = new ArrayList<>(List.of(ports, blocked, login));
    private final DetectionEngine engine = new DetectionEngine(events, alerts, configurations, policy, rules, FIXED);

    @Test
    void missingSettingsUseAllActiveDefaultsAndCopiedStrategies() {
        rules.clear();
        assertEquals(new AnalysisResult(COMPLETED, 0, 0, 0, Optional.empty()), engine.analyze());
        assertEquals(List.of("config", "events", "failed-login", "blocked-ip", "multiple-ports"), calls);
        assertEquals(defaults, List.of(login.received, blocked.received, ports.received));
    }

    @Test
    void savedEmptySettingsSkipHistory() {
        configurations.saved = Optional.of(List.of());
        assertEquals(new AnalysisResult(NO_ACTIVE_RULES, 0, 0, 0, Optional.empty()), engine.analyze());
        assertEquals(List.of("config"), calls);
    }

    @Test
    void emptyHistorySkipsEvaluation() {
        events.history = List.of();
        assertEquals(new AnalysisResult(NO_EVENTS, 0, 0, 0, Optional.empty()), engine.analyze());
        assertEquals(List.of("config", "events"), calls);
    }

    @Test
    void oneActiveRuleUsesSnapshotEvenWhenSourceChangesDuringRead() {
        RuleConfiguration custom = configuration(BLOCKED_IP, Severity.CRITICAL);
        List<RuleConfiguration> source = new ArrayList<>(List.of(custom));
        configurations.saved = Optional.of(source);
        events.onRead = source::clear;
        blocked.matches = List.of(match(BLOCKED_IP, 0));

        assertEquals(completed(1, 1, 0), engine.analyze());
        assertEquals(List.of("config", "events", "blocked-ip", "keys", "save"), calls);
        assertEquals(custom, blocked.received);
        assertEquals(Severity.CRITICAL, alerts.batch.getFirst().severity());
    }

    @Test
    void allRulesFinishBeforeOneBatchWithConfiguredSeveritiesAndOneTimestamp() {
        configurations.saved = Optional.of(List.of(configuration(FAILED_LOGIN, Severity.LOW),
                configuration(BLOCKED_IP, Severity.MEDIUM), configuration(MULTIPLE_PORTS, Severity.CRITICAL)));
        login.matches = List.of(match(FAILED_LOGIN, 0));
        blocked.matches = List.of(match(BLOCKED_IP, 0));
        ports.matches = List.of(match(MULTIPLE_PORTS, 0));
        Clock countingClock = new Clock() {
            @Override public ZoneId getZone() { return FIXED.getZone(); }
            @Override public Clock withZone(ZoneId zone) { return FIXED.withZone(zone); }
            @Override public Instant instant() {
                calls.add("clock");
                return FIXED.instant();
            }
        };
        DetectionEngine timed = new DetectionEngine(events, alerts, configurations, policy, rules, countingClock);

        assertEquals(completed(3, 3, 0), timed.analyze());
        assertEquals(List.of("config", "events", "failed-login", "blocked-ip", "multiple-ports",
                "keys", "clock", "save"), calls);
        assertEquals(List.of(Severity.LOW, Severity.MEDIUM, Severity.CRITICAL),
                alerts.batch.stream().map(Alert::severity).toList());
        for (Alert alert : alerts.batch) {
            assertEquals(FIXED.instant(), alert.detectedAt());
            assertEquals(AlertStatus.UNREVIEWED, alert.status());
        }
    }

    @Test
    void combinesLocalDuplicatesExistingKeysAndSaveConflicts() {
        Detection first = match(FAILED_LOGIN, 0);
        Detection repeat = new Detection(first.key(), "Powtórzenie", "Opis", Optional.empty());
        Detection reviewed = match(FAILED_LOGIN, 1);
        Detection conflict = match(BLOCKED_IP, 0);
        login.matches = List.of(first, repeat, reviewed, reviewed);
        blocked.matches = List.of(conflict);
        alerts.existing = Set.of(reviewed.key());
        alerts.conflicts = 1;

        assertEquals(completed(5, 1, 4), engine.analyze());
        assertEquals(Set.of(first.key(), reviewed.key(), conflict.key()), alerts.queried);
        assertEquals(List.of(first.key(), conflict.key()), alerts.batch.stream().map(Alert::key).toList());
        assertEquals(first.threatName(), alerts.batch.getFirst().threatName());
    }

    @Test
    void allKeysAlreadyExistSoNoSaveIsAttempted() {
        Detection detection = match(FAILED_LOGIN, 0);
        login.matches = List.of(detection, detection);
        alerts.existing = Set.of(detection.key());
        assertEquals(completed(2, 0, 2), engine.analyze());
        assertEquals(List.of("config", "events", "failed-login", "blocked-ip", "multiple-ports", "keys"), calls);
    }

    @Test
    void saveCanReportOnlyConflicts() {
        login.matches = List.of(match(FAILED_LOGIN, 0));
        alerts.conflicts = 1;
        assertEquals(completed(1, 0, 1), engine.analyze());
    }

    @Test
    void subsequentAnalysisReloadsSettingsAndHistoryAndStartsWithFreshCounts() {
        login.matches = List.of(match(FAILED_LOGIN, 0), match(FAILED_LOGIN, 0));
        assertEquals(completed(2, 1, 1), engine.analyze());
        calls.clear();
        configurations.saved = Optional.of(List.of(configuration(MULTIPLE_PORTS, Severity.LOW)));
        events.history = List.of(event());
        ports.matches = List.of(match(MULTIPLE_PORTS, 0));
        assertEquals(completed(1, 1, 0), engine.analyze());
        assertEquals(List.of("config", "events", "multiple-ports", "keys", "save"), calls);
        assertEquals(ports.matches.getFirst().key(), alerts.batch.getFirst().key());
    }

    @Test
    void configurationFailureDoesNotUseDefaults() {
        configurations.fail = true;
        assertFailure(0, 0);
        assertEquals(List.of("config"), calls);
    }

    @Test
    void missingStrategyFailsBeforeReadingHistory() {
        DetectionEngine incomplete = new DetectionEngine(events, alerts, configurations, policy, List.of(login), FIXED);
        assertEquals(FAILED, incomplete.analyze().outcome());
        assertEquals(List.of("config"), calls);
    }

    @Test
    void duplicateActiveSettingsFailBeforeReadingHistory() {
        configurations.saved = Optional.of(List.of(defaults.getFirst(), defaults.getFirst()));
        assertFailure(0, 0);
        assertEquals(List.of("config"), calls);
    }

    @Test
    void historyFailureSkipsRules() {
        events.fail = true;
        assertFailure(0, 0);
        assertEquals(List.of("config", "events"), calls);
    }

    @Test
    void ruleFailureDiscardsEarlierMatchesAndStopsEvaluation() {
        login.matches = List.of(match(FAILED_LOGIN, 0));
        blocked.failure = new IllegalArgumentException(UNSAFE);
        assertFailure(0, 0);
        assertEquals(List.of("config", "events", "failed-login", "blocked-ip"), calls);
    }

    @Test
    void unexpectedProgrammingErrorPropagatesWithoutSaving() {
        blocked.failure = new IllegalStateException();
        assertSame(blocked.failure, assertThrows(IllegalStateException.class, engine::analyze));
        assertEquals(List.of("config", "events", "failed-login", "blocked-ip"), calls);
    }

    @Test
    void strategyCannotAttributeItsDetectionToAnotherRule() {
        login.matches = List.of(match(BLOCKED_IP, 0));
        assertThrows(IllegalStateException.class, engine::analyze);
        assertEquals(List.of("config", "events", "failed-login"), calls);
    }

    @Test
    void keyLookupFailureKeepsOnlyLocalDuplicates() {
        login.matches = List.of(match(FAILED_LOGIN, 0), match(FAILED_LOGIN, 0), match(FAILED_LOGIN, 1));
        alerts.failLookup = true;
        assertFailure(3, 1);
        assertEquals(List.of("config", "events", "failed-login", "blocked-ip", "multiple-ports", "keys"), calls);
    }

    @Test
    void saveFailureKeepsLocalAndExistingDuplicatesWithoutRetry() {
        login.matches = List.of(match(FAILED_LOGIN, 0), match(FAILED_LOGIN, 0), match(FAILED_LOGIN, 1));
        alerts.existing = Set.of(login.matches.getFirst().key());
        alerts.failSave = true;
        assertFailure(3, 2);
        assertEquals(List.of("config", "events", "failed-login", "blocked-ip", "multiple-ports", "keys", "save"), calls);
    }

    @Test
    void rejectsDuplicateRuleIdsAndEmptyRegistry() {
        assertThrows(IllegalArgumentException.class, () -> new DetectionEngine(events, alerts, configurations,
                policy, List.of(login, new Rule(new RuleId("failed-login"))), FIXED));
        assertThrows(IllegalArgumentException.class,
                () -> new DetectionEngine(events, alerts, configurations, policy, List.of(), FIXED));
    }

    @Test
    void rejectsNullDependenciesAndInvalidStrategies() {
        assertThrows(NullPointerException.class,
                () -> new DetectionEngine(null, alerts, configurations, policy, rules, FIXED));
        assertThrows(NullPointerException.class,
                () -> new DetectionEngine(events, null, configurations, policy, rules, FIXED));
        assertThrows(NullPointerException.class,
                () -> new DetectionEngine(events, alerts, null, policy, rules, FIXED));
        assertThrows(NullPointerException.class,
                () -> new DetectionEngine(events, alerts, configurations, null, rules, FIXED));
        assertThrows(NullPointerException.class,
                () -> new DetectionEngine(events, alerts, configurations, policy, null, FIXED));
        assertThrows(NullPointerException.class,
                () -> new DetectionEngine(events, alerts, configurations, policy, rules, null));
        assertThrows(NullPointerException.class,
                () -> new DetectionEngine(events, alerts, configurations, policy, Arrays.asList(login, null), FIXED));
        assertThrows(NullPointerException.class,
                () -> new DetectionEngine(events, alerts, configurations, policy, List.of(new Rule(null)), FIXED));
    }

    private AnalysisResult completed(long detections, int saved, long duplicates) {
        return new AnalysisResult(COMPLETED, detections, saved, duplicates, Optional.empty());
    }

    private void assertFailure(long detections, long duplicates) {
        AnalysisResult result = engine.analyze();
        assertEquals(FAILED, result.outcome());
        assertEquals(detections, result.detectionCount());
        assertEquals(0, result.savedCount());
        assertEquals(duplicates, result.duplicateCount());
        assertFalse(result.error().orElseThrow().message().contains(UNSAFE));
    }

    private RuleConfiguration configuration(RuleId id, Severity severity) {
        RuleConfiguration original = defaults.stream().filter(c -> c.ruleId().equals(id)).findFirst().orElseThrow();
        return new RuleConfiguration(id, true, severity, original.parameters());
    }

    private Event event() {
        return new Event(UUID.randomUUID(), EventKind.LOGIN, "test", Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), OptionalInt.empty());
    }

    private Detection match(RuleId id, int index) {
        DetectionKey key = DetectionKey.of(id, List.of(events.history.get(index).id()));
        return new Detection(key, "Test", "Opis", Optional.empty());
    }

    private RepositoryException repositoryFailure() {
        return new RepositoryException(new OperationError(UNSAFE));
    }

    private final class Rule implements DetectionRule {
        private final RuleId id;
        private List<Detection> matches = List.of();
        private RuleConfiguration received;
        private RuntimeException failure;

        private Rule(RuleId id) {
            this.id = id;
        }

        @Override public RuleId id() { return id; }

        @Override
        public List<Detection> evaluate(List<Event> history, RuleConfiguration configuration) {
            calls.add(id.value());
            assertEquals(events.history, history);
            assertEquals(id, configuration.ruleId());
            received = configuration;
            if (failure != null) {
                throw failure;
            }
            return matches;
        }
    }

    private final class Configurations implements RuleConfigurationRepository {
        private Optional<List<RuleConfiguration>> saved = Optional.empty();
        private boolean fail;

        @Override
        public Optional<List<RuleConfiguration>> loadActiveConfigurations() {
            calls.add("config");
            if (fail) {
                throw repositoryFailure();
            }
            return saved;
        }

        @Override public Optional<List<RuleConfiguration>> loadAll() { throw new AssertionError(); }
        @Override public void saveAll(ValidatedRuleSettings settings) { throw new AssertionError(); }
    }

    private final class Events implements EventRepository {
        private List<Event> history = List.of(event(), event());
        private Runnable onRead = () -> {};
        private boolean fail;

        @Override
        public List<Event> findAll() {
            calls.add("events");
            if (fail) {
                throw repositoryFailure();
            }
            onRead.run();
            return history;
        }

        @Override public int saveBatch(List<ImportRecord> records) { throw new AssertionError(); }
        @Override public RelatedEventsResult findByIds(Set<UUID> ids) { throw new AssertionError(); }
        @Override public List<Event> findEvents(EventQuery query) { throw new AssertionError(); }
        @Override public Optional<Event> findById(UUID id) { throw new AssertionError(); }
    }

    private final class Alerts implements AlertRepository {
        private Set<DetectionKey> existing = Set.of();
        private Set<DetectionKey> queried;
        private List<Alert> batch;
        private int conflicts;
        private boolean failLookup;
        private boolean failSave;

        @Override
        public Set<DetectionKey> findExistingKeys(Set<DetectionKey> keys) {
            calls.add("keys");
            assertFalse(keys.isEmpty());
            queried = Set.copyOf(keys);
            if (failLookup) {
                throw repositoryFailure();
            }
            return existing;
        }

        @Override
        public AlertBatchResult saveNewBatch(List<Alert> alerts) {
            calls.add("save");
            assertFalse(alerts.isEmpty());
            assertTrue(alerts.stream().noneMatch(a -> existing.contains(a.key())));
            if (failSave) {
                throw repositoryFailure();
            }
            batch = List.copyOf(alerts);
            return new AlertBatchResult(batch.size() - conflicts, conflicts);
        }

        @Override public List<Alert> findAlerts(AlertCriteria criteria) { throw new AssertionError(); }
        @Override public Optional<Alert> findById(UUID id) { throw new AssertionError(); }
        @Override public ReviewResult markAsReviewed(UUID id) { throw new AssertionError(); }
    }
}
