package application.configuration;

import domain.BlockedIpParameters;
import domain.IpAddress;
import domain.RuleConfiguration;
import domain.RuleId;
import domain.RuleParameters;
import domain.Severity;
import domain.WindowParameters;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Wspólny katalog reguł, ustawienia początkowe i walidacja całego formularza. */
public final class RuleConfigurationPolicy {
    public static final RuleId FAILED_LOGIN = new RuleId("failed-login");
    public static final RuleId BLOCKED_IP = new RuleId("blocked-ip");
    public static final RuleId MULTIPLE_PORTS = new RuleId("multiple-ports");

    private static final List<RuleConfiguration> DEFAULTS = List.of(
            new RuleConfiguration(FAILED_LOGIN, true, Severity.HIGH, new WindowParameters(5, Duration.ofSeconds(60))),
            new RuleConfiguration(BLOCKED_IP, true, Severity.HIGH, new BlockedIpParameters(
                    Set.of(IpAddress.parse("192.0.2.10"), IpAddress.parse("2001:db8::10")))),
            new RuleConfiguration(MULTIPLE_PORTS, true, Severity.MEDIUM, new WindowParameters(10, Duration.ofSeconds(30))));

    /** Niezmienny zestaw, wspólny dla pierwszego odczytu i przywracania ustawień. */
    public List<RuleConfiguration> createDefaults() {
        return DEFAULTS;
    }

    /** Sprawdza kompletność i typy również przy odtwarzaniu obiektów domenowych z bazy. */
    public static boolean hasExpectedRules(List<RuleConfiguration> rules) {
        return rules.size() == DEFAULTS.size() && DEFAULTS.stream().allMatch(expected ->
                rules.stream().anyMatch(rule -> rule.ruleId().equals(expected.ruleId())
                        && expected.parameters().getClass().isInstance(rule.parameters())));
    }

    /** Zwraca wszystkie błędy pól, również dla reguł wyłączonych. Nie modyfikuje formularza. */
    public ValidationResult validate(ConfigurationDraft draftSnapshot) {
        Objects.requireNonNull(draftSnapshot, "draftSnapshot");
        List<FieldError> errors = new ArrayList<>();
        List<RuleConfiguration> rules = new ArrayList<>();
        Set<RuleId> remaining = new HashSet<>(draftSnapshot.ruleIds());
        for (RuleConfiguration expected : DEFAULTS) {
            RuleId id = expected.ruleId();
            if (!remaining.remove(id)) {
                errors.add(new FieldError(id, "ruleId", "Brakuje wymaganej reguły."));
                continue;
            }
            Map<String, String> fields = draftSnapshot.fieldsFor(id);
            int before = errors.size();
            String enabled = fields.get("enabled");
            if (!"true".equals(enabled) && !"false".equals(enabled)) {
                errors.add(new FieldError(id, "enabled", "Wybierz true albo false."));
            }
            Severity severity = null;
            try {
                severity = Severity.valueOf(fields.getOrDefault("severity", ""));
            } catch (IllegalArgumentException ex) {
                errors.add(new FieldError(id, "severity", "Wybierz LOW, MEDIUM, HIGH albo CRITICAL."));
            }
            RuleParameters parameters = switch (expected.parameters()) {
                case WindowParameters ignored -> window(id, fields, errors);
                case BlockedIpParameters ignored -> addresses(id, fields, errors);
            };
            if (errors.size() == before) {
                rules.add(new RuleConfiguration(id, Boolean.parseBoolean(enabled), severity, parameters));
            }
        }
        for (RuleId id : remaining) {
            errors.add(new FieldError(id, "ruleId", "Nieznana reguła."));
        }
        return errors.isEmpty() ? ValidationResult.valid(new ValidatedRuleSettings(rules))
                : ValidationResult.invalid(errors);
    }

    private WindowParameters window(RuleId id, Map<String, String> fields, List<FieldError> errors) {
        if (!fields.keySet().equals(Set.of("enabled", "severity", "threshold", "windowSeconds"))) {
            errors.add(new FieldError(id, "parameters", "Reguła wymaga progu i okna czasowego."));
            return null;
        }
        int threshold = number(fields.get("threshold"));
        int seconds = number(fields.get("windowSeconds"));
        boolean valid = true;
        if (threshold < 2 || threshold > 1000) {
            errors.add(new FieldError(id, "threshold", "Podaj próg od 2 do 1000."));
            valid = false;
        }
        if (seconds < 1 || seconds > 3600) {
            errors.add(new FieldError(id, "windowSeconds", "Podaj od 1 do 3600 pełnych sekund."));
            valid = false;
        }
        return valid ? new WindowParameters(threshold, Duration.ofSeconds(seconds)) : null;
    }

    private int number(String value) {
        try {
            return Integer.parseInt(value.strip());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private BlockedIpParameters addresses(RuleId id, Map<String, String> fields, List<FieldError> errors) {
        if (!fields.keySet().equals(Set.of("enabled", "severity", "addresses"))) {
            errors.add(new FieldError(id, "parameters", "Reguła wymaga listy adresów IP."));
            return null;
        }
        String text = fields.get("addresses").strip();
        Set<IpAddress> addresses = new HashSet<>();
        if (!text.isEmpty()) {
            for (String token : text.split("\\s*,\\s*|\\s+", -1)) {
                try {
                    addresses.add(IpAddress.parse(token));
                } catch (IllegalArgumentException ex) {
                    errors.add(new FieldError(id, "addresses", "Podaj pojedyncze adresy IPv4 lub IPv6 bez CIDR."));
                    return null;
                }
                if (addresses.size() > 1024) {
                    errors.add(new FieldError(id, "addresses", "Lista może zawierać do 1024 różnych adresów IP."));
                    return null;
                }
            }
        }
        return new BlockedIpParameters(addresses);
    }
}
