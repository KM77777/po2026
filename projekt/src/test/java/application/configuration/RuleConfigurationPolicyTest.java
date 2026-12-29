package application.configuration;

import domain.BlockedIpParameters;
import domain.IpAddress;
import domain.RuleConfiguration;
import domain.RuleId;
import domain.Severity;
import domain.WindowParameters;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import static application.configuration.RuleConfigurationPolicy.*;
import static org.junit.jupiter.api.Assertions.*;

class RuleConfigurationPolicyTest {
    private final RuleConfigurationPolicy policy = new RuleConfigurationPolicy();
    private final ConfigurationDraft draft = ConfigurationDraft.from(policy.createDefaults());

    @Test
    void defaultsRoundTripWithoutChanges() {
        var defaults = List.of(
                new RuleConfiguration(new RuleId("failed-login"), true, Severity.HIGH,
                        new WindowParameters(5, Duration.ofSeconds(60))),
                new RuleConfiguration(new RuleId("blocked-ip"), true, Severity.HIGH, new BlockedIpParameters(
                        Set.of(IpAddress.parse("192.0.2.10"), IpAddress.parse("2001:db8::10")))),
                new RuleConfiguration(new RuleId("multiple-ports"), true, Severity.MEDIUM,
                        new WindowParameters(10, Duration.ofSeconds(30))));
        assertEquals(defaults, policy.createDefaults());
        assertEquals(defaults, policy.validate(draft).settings().orElseThrow().configurations());
        assertThrows(UnsupportedOperationException.class, policy.createDefaults()::clear);
        assertThrows(NullPointerException.class, () -> policy.validate(null));
    }

    @ParameterizedTest
    @CsvSource({"2,1", "1000,3600"})
    void acceptsBothEndsForBothWindowRules(int threshold, int seconds) {
        for (RuleId id : List.of(FAILED_LOGIN, MULTIPLE_PORTS)) {
            draft.applyChanges(id, Map.of("threshold", "" + threshold, "windowSeconds", "" + seconds));
        }
        var rules = policy.validate(draft).settings().orElseThrow().configurations();
        var expected = new WindowParameters(threshold, Duration.ofSeconds(seconds));
        assertEquals(expected, rules.getFirst().parameters());
        assertEquals(expected, rules.getLast().parameters());
    }

    @ParameterizedTest
    @CsvSource({"threshold,1", "threshold,1001", "threshold,999999999999", "threshold,''",
            "windowSeconds,0", "windowSeconds,3601", "windowSeconds,0.5", "windowSeconds,bad",
            "enabled,yes", "enabled,1", "severity,high", "severity,UNKNOWN", "severity,''"})
    void invalidFieldPreventsSavingEvenWhenDisabled(String field, String value) {
        draft.applyChanges(MULTIPLE_PORTS, Map.of("enabled", "false"));
        draft.applyChanges(MULTIPLE_PORTS, Map.of(field, value));
        ValidationResult result = policy.validate(draft);
        assertTrue(result.settings().isEmpty());
        assertEquals(1, result.errors().size());
        assertEquals(field, result.errors().getFirst().field());
        assertEquals(MULTIPLE_PORTS, result.errors().getFirst().ruleId());
    }

    @ParameterizedTest
    @EnumSource(Severity.class)
    void acceptsAllSeveritiesAndDisabledState(Severity severity) {
        draft.applyChanges(FAILED_LOGIN, Map.of("enabled", "false", "severity", severity.name()));
        var login = policy.validate(draft).settings().orElseThrow().configurations().getFirst();
        assertFalse(login.enabled());
        assertEquals(severity, login.severity());
    }

    @Test
    void reportsSeveralErrorsWithoutEchoingInput() {
        draft.applyChanges(FAILED_LOGIN, Map.of("threshold", "0", "windowSeconds", "0", "enabled", "demo"));
        draft.applyChanges(BLOCKED_IP, Map.of("addresses", "private-test-value"));
        var result = policy.validate(draft);
        assertEquals(4, result.errors().size());
        assertFalse(result.errors().toString().contains("private-test-value"));
        assertTrue(result.settings().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"localhost", "192.0.2.1/32", "2001:db8::/64", "192.0.2.256", ":::", "192.0.2.1,", ","})
    void rejectsInvalidAddresses(String text) {
        draft.applyChanges(BLOCKED_IP, Map.of("addresses", text));
        assertEquals("addresses", policy.validate(draft).errors().getFirst().field());
    }

    @Test
    void normalizesAddressesAndAllowsEmptyList() {
        draft.applyChanges(BLOCKED_IP, Map.of("addresses", "2001:db8::1, 2001:0db8:0:0:0:0:0:1\n192.0.2.1"));
        assertEquals(2, blocked().addresses().size());
        draft.applyChanges(BLOCKED_IP, Map.of("addresses", "  "));
        assertTrue(blocked().addresses().isEmpty());
    }

    private BlockedIpParameters blocked() {
        return (BlockedIpParameters) policy.validate(draft).settings().orElseThrow().configurations().get(1).parameters();
    }

    @Test
    void enforcesDistinctAddressLimitAfterNormalization() {
        String list = IntStream.range(0, 1024).mapToObj(i -> "2001:db8::" + Integer.toHexString(i))
                .collect(Collectors.joining("\n"));
        draft.applyChanges(BLOCKED_IP, Map.of("addresses", list + "\n2001:db8::1"));
        assertEquals(1024, blocked().addresses().size());
        draft.applyChanges(BLOCKED_IP, Map.of("addresses", list + "\n192.0.2.1"));
        assertFalse(policy.validate(draft).isValid());
    }

    @Test
    void rejectsMissingUnknownDuplicateAndMismatchedParameters() {
        var rules = new ArrayList<>(policy.createDefaults());
        var login = rules.removeFirst();
        assertEquals(FAILED_LOGIN, policy.validate(ConfigurationDraft.from(rules)).errors().getFirst().ruleId());
        rules.add(new RuleConfiguration(new RuleId("unknown"), true, Severity.LOW, login.parameters()));
        assertEquals(2, policy.validate(ConfigurationDraft.from(rules)).errors().size());
        assertThrows(IllegalArgumentException.class, () -> new ValidatedRuleSettings(rules));
        rules.set(2, rules.getFirst());
        assertFalse(hasExpectedRules(rules));
        rules.set(2, new RuleConfiguration(FAILED_LOGIN, true, Severity.LOW, new BlockedIpParameters(Set.of())));
        assertFalse(policy.validate(ConfigurationDraft.from(rules)).isValid());
        assertThrows(IllegalArgumentException.class, () -> new ValidatedRuleSettings(rules));
        draft.applyChanges(BLOCKED_IP, Map.of("threshold", "15"));
        assertFalse(policy.validate(draft).isValid());
    }
}
