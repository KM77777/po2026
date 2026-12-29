package application.analysis;

import application.configuration.RuleConfigurationPolicy;
import domain.BlockedIpParameters;
import domain.Detection;
import domain.DetectionKey;
import domain.Event;
import domain.RuleConfiguration;
import domain.RuleId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Sprawdza oba adresy niezależnie od rodzaju i czasu zdarzenia. */
public final class BlockedIpRule implements DetectionRule {
    @Override
    public RuleId id() {
        return RuleConfigurationPolicy.BLOCKED_IP;
    }

    @Override
    public List<Detection> evaluate(List<Event> events, RuleConfiguration configuration) {
        Objects.requireNonNull(events, "events");
        Objects.requireNonNull(configuration, "configuration");
        if (!id().equals(configuration.ruleId())
                || !(configuration.parameters() instanceof BlockedIpParameters parameters)) {
            throw new IllegalArgumentException("Expected blocked-ip configuration with address parameters");
        }

        var blocked = parameters.addresses();
        List<Detection> detections = new ArrayList<>();
        for (Event event : events) {
            Objects.requireNonNull(event, "event");
            if (!configuration.enabled()) {
                continue;
            }
            boolean source = event.sourceIp().filter(blocked::contains).isPresent();
            boolean destination = event.destinationIp().filter(blocked::contains).isPresent();
            if (source || destination) {
                detections.add(new Detection(DetectionKey.of(id(), List.of(event.id())),
                        "Aktywność z blokowanym adresem IP", description(source, destination), event.sourceIp()));
            }
        }
        return List.copyOf(detections);
    }

    private static String description(boolean source, boolean destination) {
        if (source && destination) {
            return "Adresy IP źródła i celu znajdują się na liście blokowanych.";
        }
        return source ? "Adres IP źródła znajduje się na liście blokowanych."
                : "Adres IP celu znajduje się na liście blokowanych.";
    }
}
