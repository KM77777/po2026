package application.analysis;

import application.configuration.RuleConfigurationPolicy;
import domain.BlockedIpParameters;
import domain.Detection;
import domain.DetectionKey;
import domain.Event;
import domain.EventKind;
import domain.IpAddress;
import domain.LoginOutcome;
import domain.RuleConfiguration;
import domain.Severity;
import domain.WindowParameters;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static application.configuration.RuleConfigurationPolicy.BLOCKED_IP;
import static application.configuration.RuleConfigurationPolicy.FAILED_LOGIN;
import static org.junit.jupiter.api.Assertions.*;

class BlockedIpRuleTest {
    private static final IpAddress IPV4 = IpAddress.parse("192.0.2.10");
    private static final IpAddress IPV6 = IpAddress.parse("2001:db8::10");
    private static final IpAddress OTHER = IpAddress.parse("198.51.100.8");
    private final DetectionRule rule = new BlockedIpRule();
    private final RuleConfiguration defaults = new RuleConfigurationPolicy().createDefaults().stream()
            .filter(configuration -> BLOCKED_IP.equals(configuration.ruleId())).findFirst().orElseThrow();

    private static Event connection(IpAddress source, IpAddress destination) {
        return new Event(UUID.randomUUID(), EventKind.CONNECTION, "ufw", Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.ofNullable(source),
                Optional.ofNullable(destination), OptionalInt.empty());
    }

    @Test
    void usesSharedIdentifier() {
        assertEquals(BLOCKED_IP, rule.id());
    }

    @ParameterizedTest
    @CsvSource({
            "192.0.2.10,198.51.100.8,źródła",
            "198.51.100.8,192.0.2.10,celu",
            "2001:0DB8:0000:0000:0000:0000:0000:0010,,źródła",
            ",2001:db8::10,celu",
            "192.0.2.10,2001:db8::10,źródła i celu",
            "192.0.2.10,192.0.2.10,źródła i celu"
    })
    void detectsOnceWithoutTimeOrPortAndKeepsActualSource(String source, String destination, String side) {
        Event event = connection(source == null ? null : IpAddress.parse(source),
                destination == null ? null : IpAddress.parse(destination));
        List<Detection> result = rule.evaluate(List.of(event), defaults);

        assertEquals(1, result.size());
        Detection detection = result.getFirst();
        assertEquals(DetectionKey.of(BLOCKED_IP, List.of(event.id())), detection.key());
        assertEquals(event.sourceIp(), detection.sourceIp());
        assertEquals("Aktywność z blokowanym adresem IP", detection.threatName());
        assertTrue(detection.description().contains(side));
    }

    @Test
    void ignoresMissingAndUnlistedAddresses() {
        assertTrue(rule.evaluate(List.of(), defaults).isEmpty());
        assertTrue(rule.evaluate(List.of(connection(null, null), connection(OTHER, null),
                connection(null, OTHER), connection(OTHER, OTHER)), defaults).isEmpty());
    }

    @Test
    void checksLoginsAndOtherEventsWithoutCopyingUntrustedDescription() {
        Event login = new Event(UUID.randomUUID(), EventKind.LOGIN, "openssh", Optional.of(Instant.EPOCH),
                Optional.of("synthetic-marker"), Optional.of(LoginOutcome.SUCCESS), Optional.of(IPV4),
                Optional.empty(), OptionalInt.empty());
        Event other = new Event(UUID.randomUUID(), EventKind.OTHER, "test", Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(IPV6), OptionalInt.empty());
        List<Detection> result = rule.evaluate(List.of(login, other), defaults);

        assertEquals(2, result.size());
        assertEquals(Set.of(DetectionKey.of(BLOCKED_IP, List.of(login.id())),
                        DetectionKey.of(BLOCKED_IP, List.of(other.id()))),
                Set.of(result.getFirst().key(), result.getLast().key()));
        assertTrue(result.stream().noneMatch(detection -> detection.description().contains("synthetic-marker")));
    }

    @Test
    void respectsCustomEmptyAndDisabledConfigurationsWithoutRetainingState() {
        var empty = new RuleConfiguration(BLOCKED_IP, true, Severity.LOW, new BlockedIpParameters(Set.of()));
        var disabled = new RuleConfiguration(BLOCKED_IP, false, Severity.HIGH, defaults.parameters());
        var custom = new RuleConfiguration(BLOCKED_IP, true, Severity.CRITICAL, new BlockedIpParameters(Set.of(OTHER)));
        Event first = connection(IPV4, null);
        Event second = connection(OTHER, null);
        List<Event> events = List.of(first, second);

        assertTrue(rule.evaluate(events, empty).isEmpty());
        assertTrue(rule.evaluate(events, disabled).isEmpty());
        assertEquals(List.of(DetectionKey.of(BLOCKED_IP, List.of(second.id()))),
                rule.evaluate(events, custom).stream().map(Detection::key).toList());
        assertEquals(List.of(DetectionKey.of(BLOCKED_IP, List.of(first.id()))),
                rule.evaluate(events, defaults).stream().map(Detection::key).toList());
    }

    @Test
    void preservesInputAndReturnsImmutableSnapshotForDistinctEventsWithSameAddresses() {
        List<Event> original = List.of(connection(IPV4, IPV6), connection(null, null), connection(IPV4, IPV6));
        var input = new ArrayList<>(original);
        List<Detection> result = rule.evaluate(input, defaults);

        assertEquals(original, input);
        input.clear();
        assertEquals(2, result.size());
        assertNotEquals(result.getFirst().key(), result.getLast().key());
        assertThrows(UnsupportedOperationException.class, result::clear);
        assertThrows(UnsupportedOperationException.class, () -> result.getFirst().key().eventIds().clear());
    }

    @Test
    void rejectsWrongIdOrParameterTypeEvenWithoutEvents() {
        var wrongId = new RuleConfiguration(FAILED_LOGIN, true, Severity.HIGH, defaults.parameters());
        var wrongType = new RuleConfiguration(BLOCKED_IP, true, Severity.HIGH,
                new WindowParameters(5, Duration.ofSeconds(60)));
        assertThrows(IllegalArgumentException.class, () -> rule.evaluate(List.of(), wrongId));
        assertThrows(IllegalArgumentException.class, () -> rule.evaluate(List.of(), wrongType));
    }

    @Test
    void rejectsNullArgumentsAndElements() {
        assertThrows(NullPointerException.class, () -> rule.evaluate(null, defaults));
        assertThrows(NullPointerException.class, () -> rule.evaluate(List.of(), null));
        assertThrows(NullPointerException.class, () -> rule.evaluate(Collections.singletonList(null), defaults));
    }
}
