package application.analysis;

import application.configuration.RuleConfigurationPolicy;
import domain.Detection;
import domain.DetectionKey;
import domain.Event;
import domain.EventKind;
import domain.IpAddress;
import domain.LoginOutcome;
import domain.RuleConfiguration;
import domain.RuleId;
import domain.WindowParameters;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Wykrywa rozłączne sekwencje nieudanych logowań dla każdego źródłowego IP. */
public final class FailedLoginRule implements DetectionRule {
    @Override
    public RuleId id() {
        return RuleConfigurationPolicy.FAILED_LOGIN;
    }

    @Override
    public List<Detection> evaluate(List<Event> events, RuleConfiguration configuration) {
        Objects.requireNonNull(events, "events");
        Objects.requireNonNull(configuration, "configuration");
        if (!id().equals(configuration.ruleId())
                || !(configuration.parameters() instanceof WindowParameters parameters)) {
            throw new IllegalArgumentException("Expected failed-login configuration with window parameters");
        }

        List<Event> failures = new ArrayList<>();
        for (Event event : events) {
            Objects.requireNonNull(event, "event");
            if (configuration.enabled() && event.kind() == EventKind.LOGIN
                    && event.loginOutcome().orElse(null) == LoginOutcome.FAILURE
                    && event.sourceIp().isPresent() && event.occurredAt().isPresent()) {
                failures.add(event);
            }
        }
        // Wspólna kolejność ustala też kolejność wykryć między różnymi adresami.
        failures.sort(Comparator.comparing(FailedLoginRule::time)
                .thenComparing(event -> event.id().toString()));

        Map<IpAddress, ArrayDeque<Event>> windows = new HashMap<>();
        List<Detection> detections = new ArrayList<>();
        for (Event event : failures) {
            var source = event.sourceIp().orElseThrow();
            var window = windows.computeIfAbsent(source, ignored -> new ArrayDeque<>());
            Instant now = time(event);
            while (!window.isEmpty()
                    && Duration.between(time(window.getFirst()), now).compareTo(parameters.window()) > 0) {
                window.removeFirst();
            }
            window.addLast(event);
            if (window.size() == parameters.threshold()) {
                var key = DetectionKey.of(id(), window.stream().map(Event::id).toList());
                detections.add(new Detection(key, "Wielokrotne nieudane próby logowania",
                        "Liczba nieudanych logowań z jednego adresu IP w oknie %d s: %d."
                                .formatted(parameters.window().getSeconds(), window.size()),
                        event.sourceIp()));
                window.clear();
            }
        }
        return List.copyOf(detections);
    }

    private static Instant time(Event event) {
        return event.occurredAt().orElseThrow();
    }
}
