package application.configuration;

import domain.BlockedIpParameters;
import domain.IpAddress;
import domain.RuleConfiguration;
import domain.RuleId;
import domain.WindowParameters;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** Edytowalna kopia formularza. Wartości tekstowe mogą być niepoprawne aż do walidacji. */
public final class ConfigurationDraft {
    private final Map<RuleId, Map<String, String>> fields;

    private ConfigurationDraft(Map<RuleId, Map<String, String>> fields) {
        this.fields = fields;
    }

    /** Przyjmuje najwyżej jeden wpis dla danego ID. Nie nadpisuje duplikatów. */
    public static ConfigurationDraft from(List<RuleConfiguration> settings) {
        Map<RuleId, Map<String, String>> fields = new HashMap<>();
        for (RuleConfiguration rule : settings) {
            Map<String, String> values = new HashMap<>();
            values.put("enabled", Boolean.toString(rule.enabled()));
            values.put("severity", rule.severity().name());
            switch (rule.parameters()) {
                case WindowParameters window -> {
                    values.put("threshold", Integer.toString(window.threshold()));
                    values.put("windowSeconds", Long.toString(window.window().toSeconds()));
                }
                case BlockedIpParameters blocked -> values.put("addresses", blocked.addresses().stream()
                        .map(IpAddress::value).sorted().collect(Collectors.joining("\n")));
            }
            if (fields.putIfAbsent(rule.ruleId(), Map.copyOf(values)) != null) {
                throw new IllegalArgumentException("Duplicate rule ID");
            }
        }
        return new ConfigurationDraft(fields);
    }

    /** Zastępuje tylko podane pola istniejącej reguły. Błąd argumentu pozostawia kopię bez zmian. */
    public void applyChanges(RuleId ruleId, Map<String, String> changes) {
        Map<String, String> updated = new HashMap<>(fieldsFor(ruleId));
        updated.putAll(changes);
        fields.put(ruleId, Map.copyOf(updated));
    }

    /** Niezmienny stan pól z chwili wywołania. Nieznane ID powoduje IllegalArgumentException. */
    public Map<String, String> fieldsFor(RuleId ruleId) {
        Map<String, String> values = fields.get(Objects.requireNonNull(ruleId, "ruleId"));
        if (values == null) {
            throw new IllegalArgumentException("Unknown draft rule");
        }
        return values;
    }

    Set<RuleId> ruleIds() {
        return Set.copyOf(fields.keySet());
    }

    /** Wewnętrzne mapy są niezmienne. Każda edycja zastępuje całą mapę danej reguły. */
    public ConfigurationDraft snapshot() {
        return new ConfigurationDraft(new HashMap<>(fields));
    }
}
