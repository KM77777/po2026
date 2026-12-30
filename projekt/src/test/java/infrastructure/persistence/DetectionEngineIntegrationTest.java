package infrastructure.persistence;

import application.alerts.AlertCriteria;
import application.alerts.AlertService;
import application.alerts.ReviewStatus;
import application.analysis.AnalysisResult;
import application.analysis.BlockedIpRule;
import application.analysis.DetectionEngine;
import application.analysis.FailedLoginRule;
import application.analysis.MultiplePortsRule;
import application.configuration.ConfigurationDraft;
import application.configuration.RuleConfigurationPolicy;
import application.configuration.RuleConfigurationService;
import application.importing.ImportResult;
import application.importing.LogImporter;
import domain.Alert;
import domain.AlertStatus;
import domain.DetectionKey;
import domain.IpAddress;
import domain.RuleId;
import domain.Severity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static application.analysis.AnalysisOutcome.*;
import static application.configuration.RuleConfigurationPolicy.*;
import static org.junit.jupiter.api.Assertions.*;

class DetectionEngineIntegrationTest {
    private static final Instant START = Instant.parse("2026-12-01T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-30T12:00:00.123456789Z"), ZoneOffset.UTC);
    private static final List<Path> SAMPLES = List.of(Path.of("sample-logs/auth.log"), Path.of("sample-logs/ufw.log"));

    @TempDir
    Path directory;
    private LocalEventRepository events;
    private LocalAlertRepository alerts;
    private RuleConfigurationService settings;
    private LogImporter importer;
    private DetectionEngine engine;
    private final RuleConfigurationPolicy policy = new RuleConfigurationPolicy();

    @BeforeEach
    void openDatabase() {
        Path database = directory.resolve("mini-siem.db");
        events = new LocalEventRepository(database);
        alerts = new LocalAlertRepository(database);
        var configurations = new LocalRuleConfigurationRepository(database);
        settings = new RuleConfigurationService(configurations, policy);
        importer = new LogImporter(events);
        engine = new DetectionEngine(events, alerts, configurations, policy,
                List.of(new BlockedIpRule(), new FailedLoginRule(), new MultiplePortsRule()), CLOCK);
    }

    @Test
    void sampleLogsOnlyMatchBlockedIpAndRepeatedImportKeepsEventIds() {
        assertTrue(settings.loadAll().isEmpty());
        assertImport(5, SAMPLES);
        var history = events.findAll();
        assertEquals(5, history.size());
        assertEquals(completed(2, 2, 0), engine.analyze());
        var original = storedAlerts();
        assertEquals(2, original.size());
        assertCounts(original, 2, 0, 0);
        assertAlert(original, BLOCKED_IP, Severity.HIGH, "192.0.2.10", 0, 1);
        assertAlert(original, BLOCKED_IP, Severity.HIGH, "192.0.2.10", 3, 1);

        assertImport(0, SAMPLES);
        assertEquals(Set.copyOf(history), Set.copyOf(events.findAll()));
        assertEquals(completed(2, 0, 2), engine.analyze());
        assertEquals(Set.copyOf(original), Set.copyOf(storedAlerts()));
    }

    @Test
    void realParsersAndAllStrategiesProduceExactEventLinks() throws IOException {
        assertImport(20, syntheticLogs(1));
        assertEquals(completed(5, 5, 0), engine.analyze());
        var stored = storedAlerts();
        assertCounts(stored, 3, 1, 1);
        assertAlert(stored, FAILED_LOGIN, Severity.HIGH, "192.0.2.20", 0, 5);
        assertAlert(stored, MULTIPLE_PORTS, Severity.MEDIUM, "192.0.2.30", 5, 10);
        for (int second = 15; second < 18; second++) {
            assertAlert(stored, BLOCKED_IP, Severity.HIGH, "192.0.2.10", second, 1);
        }
    }

    @Test
    void thresholdWindowAndSeverityChangesKeepEarlierAlerts() throws IOException {
        assertImport(20, syntheticLogs(1));
        change(FAILED_LOGIN, Map.of("threshold", "6"));
        assertEquals(completed(4, 4, 0), engine.analyze());
        assertCounts(storedAlerts(), 3, 0, 1);

        change(FAILED_LOGIN, Map.of("threshold", "5", "windowSeconds", "3"));
        assertEquals(completed(4, 0, 4), engine.analyze());
        change(FAILED_LOGIN, Map.of("windowSeconds", "4"));
        assertEquals(completed(5, 1, 4), engine.analyze());
        var original = storedAlerts();
        assertAlert(original, FAILED_LOGIN, Severity.HIGH, "192.0.2.20", 0, 5);

        change(FAILED_LOGIN, Map.of("severity", "CRITICAL"));
        assertEquals(completed(5, 0, 5), engine.analyze());
        assertEquals(Set.copyOf(original), Set.copyOf(storedAlerts()));
        change(FAILED_LOGIN, Map.of("threshold", "4"));
        assertEquals(completed(5, 1, 4), engine.analyze());
        var updated = storedAlerts();
        assertEquals(6, updated.size());
        assertTrue(updated.containsAll(original));
        assertAlert(updated, FAILED_LOGIN, Severity.CRITICAL, "192.0.2.20", 0, 4);
    }

    @Test
    void replacingBlockedAddressesMatchesDestinationAndPreservesSource() {
        assertImport(5, SAMPLES);
        assertEquals(completed(2, 2, 0), engine.analyze());
        var previous = storedAlerts();
        change(BLOCKED_IP, Map.of("addresses", "2001:db8::2", "severity", "LOW"));
        assertEquals(completed(1, 1, 0), engine.analyze());
        var updated = storedAlerts();
        assertEquals(3, updated.size());
        assertTrue(updated.containsAll(previous));
        assertAlert(updated, BLOCKED_IP, Severity.LOW, "2001:db8::1", 4, 1);
    }

    @Test
    void disablingOneThenAllRulesKeepsExistingHistory() throws IOException {
        assertImport(20, syntheticLogs(1));
        change(MULTIPLE_PORTS, Map.of("enabled", "false"));
        assertEquals(completed(4, 4, 0), engine.analyze());
        var previous = storedAlerts();
        assertCounts(previous, 3, 1, 0);
        change(FAILED_LOGIN, Map.of("enabled", "false"));
        change(BLOCKED_IP, Map.of("enabled", "false"));
        assertEquals(new AnalysisResult(NO_ACTIVE_RULES, 0, 0, 0, Optional.empty()), engine.analyze());
        assertEquals(Set.copyOf(previous), Set.copyOf(storedAlerts()));
    }

    @Test
    void emptyDatabaseHasNoEvents() {
        assertEquals(new AnalysisResult(NO_EVENTS, 0, 0, 0, Optional.empty()), engine.analyze());
        assertTrue(storedAlerts().isEmpty());
    }

    @Test
    void reviewConfigurationAndLinksSurviveReanalysisAndReopening() throws IOException {
        var logs = syntheticLogs(1);
        assertImport(20, logs);
        change(MULTIPLE_PORTS, Map.of("threshold", "8", "windowSeconds", "7", "severity", "CRITICAL"));
        var configuration = settings.loadAll().orElseThrow();
        var history = events.findAll();
        assertEquals(completed(5, 5, 0), engine.analyze());
        var original = storedAlerts();
        Alert selected = assertAlert(original, MULTIPLE_PORTS, Severity.CRITICAL, "192.0.2.30", 5, 8);
        assertEquals(ReviewStatus.UPDATED, alerts.markAsReviewed(selected.id()).status());
        var expected = original.stream().map(a -> a.equals(selected) ? a.asReviewed() : a).collect(Collectors.toSet());
        assertEquals(completed(5, 0, 5), engine.analyze());
        assertEquals(expected, Set.copyOf(storedAlerts()));

        openDatabase();
        assertEquals(configuration, settings.loadAll().orElseThrow());
        assertEquals(Set.copyOf(history), Set.copyOf(events.findAll()));
        assertEquals(expected, Set.copyOf(storedAlerts()));
        assertImport(0, logs);
        assertEquals(completed(5, 0, 5), engine.analyze());
        assertEquals(expected, Set.copyOf(storedAlerts()));
        var service = new AlertService(alerts, events);
        for (Alert alert : expected) {
            var details = service.loadAlertDetails(alert.id()).orElseThrow();
            assertEquals(alert, details.alert());
            var related = details.relatedEvents().orElseThrow();
            assertTrue(related.missingIds().isEmpty());
            assertEquals(history.stream().filter(e -> alert.key().eventIds().contains(e.id())).collect(Collectors.toSet()),
                    Set.copyOf(related.found()));
        }
    }

    @Test
    void processesTenThousandRecordsAndDeduplicatesLargeBatch() throws IOException {
        // WNF-05: 500 grup po 20 zdarzeń i 5 różnych kluczy w każdej grupie.
        var logs = syntheticLogs(500);
        long start = System.nanoTime();
        var imported = importer.importFiles(logs);
        long afterImport = System.nanoTime();
        var first = engine.analyze();
        long afterFirst = System.nanoTime();
        var repeated = engine.analyze();
        long end = System.nanoTime();

        assertEquals(new ImportResult(10_000, 0, List.of(), Optional.empty()), imported);
        assertEquals(10_000, events.findAll().size());
        assertEquals(completed(2_500, 2_500, 0), first);
        assertEquals(completed(2_500, 0, 2_500), repeated);
        var stored = storedAlerts();
        assertCounts(stored, 1_500, 500, 500);
        assertEquals(2_500, stored.stream().map(Alert::key).distinct().count());
        System.out.printf(Locale.ROOT,
                "WNF-05: events=%d alerts=%d duplicates=%d import=%.3f ms first=%.3f ms repeat=%.3f ms%n",
                imported.savedCount(), stored.size(), repeated.duplicateCount(),
                (afterImport - start) / 1e6, (afterFirst - afterImport) / 1e6, (end - afterFirst) / 1e6);
    }

    private List<Path> syntheticLogs(int groups) throws IOException {
        List<String> auth = new ArrayList<>();
        List<String> network = new ArrayList<>();
        for (int group = 0; group < groups; group++) {
            // Odstęp między grupami przekracza oba domyślne okna.
            Instant base = START.plusSeconds(120L * group);
            for (int i = 0; i < 5; i++) {
                auth.add(base.plusSeconds(i)
                        + " host-a sshd[42]: Failed password for demo from 192.0.2.20 port 50000 ssh2");
            }
            for (int i = 0; i < 10; i++) {
                network.add(base.plusSeconds(5 + i)
                        + " host-b kernel: [UFW BLOCK] SRC=192.0.2.30 DST=198.51.100.1 PROTO=TCP SPT=50100 DPT="
                        + (8000 + i));
            }
            // Trzy udane logowania z blokowanego IP i dwa bez dopasowania.
            for (int i = 15; i < 20; i++) {
                String source = i < 18 ? "192.0.2.10" : "192.0.2.40";
                auth.add(base.plusSeconds(i) + " host-a sshd[43]: Accepted password for demo from "
                        + source + " port 50001 ssh2");
            }
        }
        return List.of(Files.write(directory.resolve("auth.log"), auth),
                Files.write(directory.resolve("ufw.log"), network));
    }

    private void change(RuleId id, Map<String, String> fields) {
        var draft = ConfigurationDraft.from(settings.loadAll().orElseGet(policy::createDefaults));
        draft.applyChanges(id, fields);
        assertEquals(List.of(), settings.saveDraft(draft.snapshot()));
    }

    private void assertImport(int expected, List<Path> logs) {
        assertEquals(new ImportResult(expected, 0, List.of(), Optional.empty()), importer.importFiles(logs));
    }

    private AnalysisResult completed(long detections, int saved, long duplicates) {
        return new AnalysisResult(COMPLETED, detections, saved, duplicates, Optional.empty());
    }

    private List<Alert> storedAlerts() {
        return alerts.findAlerts(new AlertCriteria());
    }

    private void assertCounts(List<Alert> stored, long blocked, long failed, long ports) {
        assertEquals(blocked + failed + ports, stored.size());
        assertEquals(blocked, stored.stream().filter(a -> a.key().ruleId().equals(BLOCKED_IP)).count());
        assertEquals(failed, stored.stream().filter(a -> a.key().ruleId().equals(FAILED_LOGIN)).count());
        assertEquals(ports, stored.stream().filter(a -> a.key().ruleId().equals(MULTIPLE_PORTS)).count());
    }

    private Alert assertAlert(List<Alert> stored, RuleId rule, Severity severity, String source,
                              int firstSecond, int count) {
        // Każdy oczekiwany rekord ma własny czas, niezależny od kolejności odczytu z SQLite.
        var history = events.findAll();
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Instant time = START.plusSeconds(firstSecond + i);
            var matching = history.stream().filter(e -> e.occurredAt().orElseThrow().equals(time)).toList();
            assertEquals(1, matching.size(), time.toString());
            ids.add(matching.getFirst().id());
        }
        var key = DetectionKey.of(rule, ids);
        var matches = stored.stream().filter(a -> a.key().equals(key)).toList();
        assertEquals(1, matches.size(), key.toString());
        Alert alert = matches.getFirst();
        assertEquals(severity, alert.severity());
        assertEquals(Optional.of(IpAddress.parse(source)), alert.sourceIp());
        assertEquals(CLOCK.instant(), alert.detectedAt());
        assertEquals(AlertStatus.UNREVIEWED, alert.status());
        return alert;
    }
}
