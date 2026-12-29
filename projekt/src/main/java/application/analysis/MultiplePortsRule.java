package application.analysis;

import application.configuration.RuleConfigurationPolicy;
import domain.Detection;
import domain.DetectionKey;
import domain.Event;
import domain.EventKind;
import domain.IpAddress;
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

/** Wykrywa próby połączenia z różnymi portami dla każdej pary źródło–cel. */
public final class MultiplePortsRule implements DetectionRule {
    private record AddressPair(IpAddress source, IpAddress destination) {}

    /** Kolejka zachowuje wszystkie próby, a licznik rozróżnia porty obecne w oknie. */
    private static final class PortWindow {
        private final ArrayDeque<Event> attempts = new ArrayDeque<>();
        private final Map<Integer, Integer> counts = new HashMap<>();

        void add(Event event, Duration duration) {
            Instant now = time(event);
            while (!attempts.isEmpty() && Duration.between(time(attempts.getFirst()), now).compareTo(duration) > 0) {
                int expiredPort = attempts.removeFirst().destinationPort().orElseThrow();
                counts.compute(expiredPort, (port, count) -> count == 1 ? null : count - 1);
            }
            attempts.addLast(event);
            counts.merge(event.destinationPort().orElseThrow(), 1, Integer::sum);
        }

        int distinctPorts() {
            return counts.size();
        }

        DetectionKey key(RuleId ruleId) {
            return DetectionKey.of(ruleId, attempts.stream().map(Event::id).toList());
        }
    }

    @Override
    public RuleId id() {
        return RuleConfigurationPolicy.MULTIPLE_PORTS;
    }

    @Override
    public List<Detection> evaluate(List<Event> events, RuleConfiguration configuration) {
        Objects.requireNonNull(events, "events");
        Objects.requireNonNull(configuration, "configuration");
        if (!id().equals(configuration.ruleId())
                || !(configuration.parameters() instanceof WindowParameters parameters)) {
            throw new IllegalArgumentException("Expected multiple-ports configuration with window parameters");
        }

        List<Event> connections = new ArrayList<>();
        for (Event event : events) {
            Objects.requireNonNull(event, "event");
            if (configuration.enabled() && event.kind() == EventKind.CONNECTION
                    && event.sourceIp().isPresent() && event.destinationIp().isPresent()
                    && event.destinationPort().isPresent() && event.occurredAt().isPresent()) {
                connections.add(event);
            }
        }
        connections.sort(Comparator.comparing(MultiplePortsRule::time)
                .thenComparing(event -> event.id().toString()));

        Map<AddressPair, PortWindow> windows = new HashMap<>();
        List<Detection> detections = new ArrayList<>();
        for (Event event : connections) {
            var pair = new AddressPair(event.sourceIp().orElseThrow(), event.destinationIp().orElseThrow());
            var window = windows.computeIfAbsent(pair, ignored -> new PortWindow());
            window.add(event, parameters.window());
            if (window.distinctPorts() == parameters.threshold()) {
                detections.add(new Detection(window.key(id()), "Próby połączenia z wieloma portami",
                        "Liczba różnych portów docelowych jednego hosta w oknie %d s: %d."
                                .formatted(parameters.window().getSeconds(), window.distinctPorts()),
                        event.sourceIp()));
                // Następna próba tej pary rozpocznie nową kolejkę z pustym licznikiem.
                windows.remove(pair);
            }
        }
        return List.copyOf(detections);
    }

    private static Instant time(Event event) {
        return event.occurredAt().orElseThrow();
    }
}
