package application.analysis;

import application.alerts.AlertBatchResult;
import application.configuration.RuleConfigurationPolicy;
import application.execution.OperationError;
import application.repository.AlertRepository;
import application.repository.EventRepository;
import application.repository.RepositoryException;
import application.repository.RuleConfigurationRepository;
import domain.Alert;
import domain.Detection;
import domain.DetectionKey;
import domain.Event;
import domain.RuleConfiguration;
import domain.RuleId;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import static application.analysis.AnalysisOutcome.*;

/** Ocenia całą historię według jednej migawki ustawień i zapisuje nowe alerty atomowo. */
public final class DetectionEngine {
    private final EventRepository events;
    private final AlertRepository alerts;
    private final RuleConfigurationRepository configurations;
    private final RuleConfigurationPolicy policy;
    private final Map<RuleId, DetectionRule> rules;
    private final Clock clock;

    /**
     * @throws NullPointerException gdy zależność, strategia lub jej identyfikator jest null
     * @throws IllegalArgumentException gdy brakuje strategii lub ich identyfikatory się powtarzają
     */
    public DetectionEngine(EventRepository events, AlertRepository alerts,
                           RuleConfigurationRepository configurations, RuleConfigurationPolicy policy,
                           Collection<? extends DetectionRule> rules, Clock clock) {
        this.events = Objects.requireNonNull(events, "events");
        this.alerts = Objects.requireNonNull(alerts, "alerts");
        this.configurations = Objects.requireNonNull(configurations, "configurations");
        this.policy = Objects.requireNonNull(policy, "policy");
        this.clock = Objects.requireNonNull(clock, "clock");
        Map<RuleId, DetectionRule> indexed = new HashMap<>();
        for (DetectionRule rule : Objects.requireNonNull(rules, "rules")) {
            RuleId id = Objects.requireNonNull(rule.id(), "rule id");
            if (indexed.putIfAbsent(id, rule) != null) {
                throw new IllegalArgumentException("Duplicate rule id");
            }
        }
        if (indexed.isEmpty()) {
            throw new IllegalArgumentException("At least one detection rule is required");
        }
        this.rules = Map.copyOf(indexed);
    }

    /**
     * Zwraca podsumowanie jednej analizy. Przewidziane błędy odczytu, konfiguracji,
     * oceny i zapisu dają FAILED. Nieoczekiwane wyjątki trafiają do wywołującego.
     */
    public AnalysisResult analyze() {
        List<RuleConfiguration> active;
        try {
            active = configurations.loadActiveConfigurations().orElseGet(policy::createDefaults)
                    .stream().filter(RuleConfiguration::enabled).toList();
        } catch (RepositoryException ex) {
            return failed(0, 0, "Nie udało się odczytać konfiguracji reguł.");
        }
        if (active.isEmpty()) {
            return new AnalysisResult(NO_ACTIVE_RULES, 0, 0, 0, Optional.empty());
        }
        Map<RuleId, RuleConfiguration> settings = new HashMap<>();
        for (RuleConfiguration configuration : active) {
            RuleId id = configuration.ruleId();
            if (!rules.containsKey(id) || settings.putIfAbsent(id, configuration) != null) {
                return failed(0, 0, "Nie można jednoznacznie przypisać strategii do aktywnych reguł.");
            }
        }

        List<Event> history;
        try {
            history = events.findAll();
        } catch (RepositoryException ex) {
            return failed(0, 0, "Nie udało się odczytać historii zdarzeń.");
        }
        if (history.isEmpty()) {
            return new AnalysisResult(NO_EVENTS, 0, 0, 0, Optional.empty());
        }

        List<List<Detection>> results = new ArrayList<>();
        long detectionCount = 0;
        for (RuleConfiguration configuration : active) {
            DetectionRule rule = rules.get(configuration.ruleId());
            List<Detection> detections;
            try {
                detections = rule.evaluate(history, configuration);
            } catch (IllegalArgumentException ex) {
                return failed(0, 0, "Nie udało się ocenić reguły wykrywania.");
            }
            if (detections.stream().anyMatch(d -> !d.key().ruleId().equals(configuration.ruleId()))) {
                throw new IllegalStateException("Detection does not belong to the evaluated rule");
            }
            detectionCount += detections.size();
            results.add(detections);
        }

        Map<DetectionKey, Detection> unique = new LinkedHashMap<>();
        for (List<Detection> detections : results) {
            // Klucze różnych strategii są rozłączne, ponieważ zawierają RuleId.
            unique.putAll(buildDetectionKeys(detections));
        }
        return saveNewAlerts(detectionCount, unique, settings);
    }

    private Map<DetectionKey, Detection> buildDetectionKeys(List<Detection> detections) {
        Map<DetectionKey, Detection> unique = new LinkedHashMap<>();
        for (Detection detection : detections) {
            unique.putIfAbsent(detection.key(), detection);
        }
        return unique;
    }

    private AnalysisResult saveNewAlerts(long detectionCount, Map<DetectionKey, Detection> unique,
                                         Map<RuleId, RuleConfiguration> settings) {
        if (unique.isEmpty()) {
            return new AnalysisResult(COMPLETED, 0, 0, 0, Optional.empty());
        }
        Set<DetectionKey> existing;
        try {
            existing = alerts.findExistingKeys(Set.copyOf(unique.keySet()));
        } catch (RepositoryException ex) {
            return failed(detectionCount, detectionCount - unique.size(), "Nie udało się sprawdzić kluczy alertów.");
        }
        unique.keySet().removeAll(existing);
        long duplicates = detectionCount - unique.size();
        if (unique.isEmpty()) {
            return new AnalysisResult(COMPLETED, detectionCount, 0, duplicates, Optional.empty());
        }

        List<Alert> batch = createAlerts(unique.values(), settings);
        AlertBatchResult saved;
        try {
            saved = alerts.saveNewBatch(batch);
        } catch (RepositoryException ex) {
            return failed(detectionCount, duplicates, "Nie udało się zapisać alertów.");
        }
        return new AnalysisResult(COMPLETED, detectionCount, saved.savedCount(),
                duplicates + saved.duplicateCount(), Optional.empty());
    }

    private List<Alert> createAlerts(Collection<Detection> newDetections, Map<RuleId, RuleConfiguration> settings) {
        Instant at = clock.instant();
        return newDetections.stream()
                .map(d -> Alert.from(d, settings.get(d.key().ruleId()).severity(), at))
                .toList();
    }

    private AnalysisResult failed(long detections, long duplicates, String message) {
        return new AnalysisResult(FAILED, detections, 0, duplicates, Optional.of(new OperationError(message)));
    }
}
