package application.configuration;

import domain.BlockedIpParameters;
import domain.IpAddress;
import domain.RuleConfiguration;
import domain.RuleId;
import domain.Severity;
import domain.WindowParameters;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ConfigurationDraftTest {
    private final RuleId login = new RuleId("failed-login");
    private final RuleId blocked = new RuleId("blocked-ip");
    private final RuleConfiguration rule = new RuleConfiguration(login, true, Severity.HIGH,
            new WindowParameters(5, Duration.ofSeconds(60)));
    private final List<RuleConfiguration> rules = List.of(rule,
            new RuleConfiguration(blocked, false, Severity.LOW,
                    new BlockedIpParameters(Set.of(IpAddress.parse("192.0.2.1")))),
            new RuleConfiguration(new RuleId("multiple-ports"), true, Severity.MEDIUM, rule.parameters()));

    @Test
    void snapshotsAndReturnedMapsStayIndependentOfEdits() {
        ConfigurationDraft draft = ConfigurationDraft.from(rules);
        Map<String, String> original = draft.fieldsFor(login);
        Map<String, String> changes = new HashMap<>(Map.of("threshold", "bad"));
        draft.applyChanges(login, changes);
        ConfigurationDraft snapshot = draft.snapshot();
        changes.clear();
        draft.applyChanges(login, Map.of("threshold", "20"));
        snapshot.applyChanges(blocked, Map.of("addresses", ""));
        assertEquals("bad", snapshot.fieldsFor(login).get("threshold"));
        assertEquals("20", draft.fieldsFor(login).get("threshold"));
        assertEquals("192.0.2.1", draft.fieldsFor(blocked).get("addresses"));
        assertEquals("5", original.get("threshold"));
        assertEquals("60", original.get("windowSeconds"));
        assertEquals(5, ((WindowParameters) rule.parameters()).threshold());
        assertThrows(UnsupportedOperationException.class, original::clear);
    }

    @Test
    void rejectsDuplicateIdsMissingRulesAndNullsWithoutPartialEdit() {
        ConfigurationDraft draft = ConfigurationDraft.from(List.of(rule));
        assertThrows(IllegalArgumentException.class, () -> ConfigurationDraft.from(List.of(rule, rule)));
        assertThrows(IllegalArgumentException.class, () -> draft.applyChanges(blocked, Map.of()));
        assertThrows(NullPointerException.class, () -> draft.fieldsFor(null));
        Map<String, String> changes = new HashMap<>();
        changes.put("threshold", "3");
        changes.put("severity", null);
        assertThrows(NullPointerException.class, () -> draft.applyChanges(login, changes));
        assertEquals("5", draft.fieldsFor(login).get("threshold"));
    }

    @Test
    void validResultHasImmutableSettingsOnly() {
        var input = new ArrayList<>(rules);
        var settings = new ValidatedRuleSettings(input);
        input.clear();
        ValidationResult result = ValidationResult.valid(settings);
        assertTrue(result.isValid());
        assertTrue(result.errors().isEmpty());
        assertEquals(rules, result.settings().orElseThrow().configurations());
        assertThrows(UnsupportedOperationException.class, settings.configurations()::clear);
        assertThrows(NullPointerException.class, () -> ValidationResult.valid(null));
        assertThrows(IllegalArgumentException.class, () -> new ValidatedRuleSettings(List.of()));
        assertThrows(IllegalArgumentException.class, () -> new ValidatedRuleSettings(List.of(rule, rule)));
    }

    @Test
    void invalidResultRequiresImmutableNonEmptyErrorsOnly() {
        var error = new FieldError(login, "threshold", "Niepoprawny próg.");
        var input = new ArrayList<>(List.of(error));
        ValidationResult result = ValidationResult.invalid(input);
        input.clear();
        assertFalse(result.isValid());
        assertTrue(result.settings().isEmpty());
        assertEquals(List.of(error), result.errors());
        assertThrows(UnsupportedOperationException.class, result.errors()::clear);
        assertThrows(IllegalArgumentException.class, () -> ValidationResult.invalid(List.of()));
        assertThrows(NullPointerException.class, () -> ValidationResult.invalid(null));
    }

    @Test
    void rejectsMalformedDiagnostics() {
        assertThrows(NullPointerException.class, () -> new FieldError(null, "threshold", "Błąd"));
        assertThrows(IllegalArgumentException.class, () -> new FieldError(login, " ", "Błąd"));
        assertThrows(IllegalArgumentException.class, () -> new FieldError(login, "enabled", " "));
        assertThrows(IllegalArgumentException.class, () -> new FieldError(login, "enabled", "A\nB"));
    }
}
