package infrastructure.persistence;

import application.alerts.AlertBatchResult;
import application.alerts.AlertCriteria;
import application.alerts.AlertService;
import application.alerts.ReviewStatus;
import application.configuration.ConfigurationDraft;
import application.configuration.RuleConfigurationPolicy;
import application.configuration.RuleConfigurationService;
import application.importing.LogImporter;
import domain.Alert;
import domain.Detection;
import domain.DetectionKey;
import domain.Event;
import domain.LoginOutcome;
import domain.Severity;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static application.configuration.RuleConfigurationPolicy.FAILED_LOGIN;
import static org.junit.jupiter.api.Assertions.*;

class SharedDatabaseIntegrationTest {
    @Test
    void importsLinksReviewsAndRestoresAllThreeRepositories(@TempDir Path directory) {
        Path file = directory.resolve("mini-siem.db");
        var events = new LocalEventRepository(file);
        var logs = List.of(Path.of("sample-logs/auth.log"), Path.of("sample-logs/ufw.log"));
        assertEquals(5, new LogImporter(events).importFiles(logs).savedCount());
        List<Event> history = events.findAll();
        List<Event> selected = history.stream()
                .filter(event -> event.loginOutcome().equals(Optional.of(LoginOutcome.FAILURE))).toList();
        assertEquals(2, selected.size());

        // Dane scenariusza powstają ręcznie, bez uruchamiania reguł analizy.
        var key = DetectionKey.of(FAILED_LOGIN, selected.stream().map(Event::id).toList());
        var detection = new Detection(key, "Test logowania", "Przykładowe powiązanie", Optional.empty());
        var alert = Alert.from(detection, Severity.HIGH, Instant.parse("2026-12-01T10:01:00.123456789Z"));
        var duplicate = Alert.from(detection, Severity.LOW, alert.detectedAt().plusSeconds(10));
        var alerts = new LocalAlertRepository(file);
        assertEquals(new AlertBatchResult(1, 0), alerts.saveNewBatch(List.of(alert)));
        assertEquals(new AlertBatchResult(0, 1), alerts.saveNewBatch(List.of(duplicate)));
        var details = new AlertService(alerts, events).loadAlertDetails(alert.id()).orElseThrow();
        assertEquals(alert, details.alert());
        assertEquals(Set.copyOf(selected), Set.copyOf(details.relatedEvents().orElseThrow().found()));
        assertTrue(details.relatedEvents().orElseThrow().missingIds().isEmpty());
        assertEquals(ReviewStatus.UPDATED, alerts.markAsReviewed(alert.id()).status());
        assertEquals(new AlertBatchResult(0, 1), alerts.saveNewBatch(List.of(duplicate)));
        assertEquals(Optional.of(alert.asReviewed()), alerts.findById(alert.id()));

        var policy = new RuleConfigurationPolicy();
        var service = new RuleConfigurationService(new LocalRuleConfigurationRepository(file), policy);
        assertTrue(service.loadAll().isEmpty());
        var draft = ConfigurationDraft.from(policy.createDefaults());
        draft.applyChanges(FAILED_LOGIN, Map.of("threshold", "9", "severity", "CRITICAL"));
        assertTrue(service.saveDraft(draft.snapshot()).isEmpty());

        var storedRules = new LocalRuleConfigurationRepository(file);
        var storedAlerts = new LocalAlertRepository(file);
        var storedEvents = new LocalEventRepository(file);
        assertEquals(policy.validate(draft).settings().orElseThrow().configurations(), storedRules.loadAll().orElseThrow());
        assertEquals(0, new LogImporter(storedEvents).importFiles(logs).savedCount());
        assertEquals(Set.copyOf(history), Set.copyOf(storedEvents.findAll()));
        assertEquals(List.of(alert.asReviewed()), storedAlerts.findAlerts(new AlertCriteria()));
        assertEquals(Set.of(key), storedAlerts.findExistingKeys(Set.of(key)));
        var restored = new AlertService(storedAlerts, storedEvents).loadAlertDetails(alert.id()).orElseThrow();
        assertEquals(alert.asReviewed(), restored.alert());
        assertEquals(Set.copyOf(selected), Set.copyOf(restored.relatedEvents().orElseThrow().found()));
        assertEquals(ReviewStatus.ALREADY_REVIEWED, storedAlerts.markAsReviewed(alert.id()).status());
    }
}
