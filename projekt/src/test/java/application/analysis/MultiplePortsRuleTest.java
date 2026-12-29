package application.analysis;

import application.configuration.RuleConfigurationPolicy;
import domain.BlockedIpParameters;
import domain.Detection;
import domain.DetectionKey;
import domain.Event;
import domain.EventKind;
import domain.IpAddress;
import domain.RuleConfiguration;
import domain.Severity;
import domain.WindowParameters;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static application.configuration.RuleConfigurationPolicy.FAILED_LOGIN;
import static application.configuration.RuleConfigurationPolicy.MULTIPLE_PORTS;
import static org.junit.jupiter.api.Assertions.*;

class MultiplePortsRuleTest {
    private static final Instant START = Instant.parse("2026-12-01T10:00:00.123456789Z");
    private static final IpAddress A = IpAddress.parse("192.0.2.1");
    private static final IpAddress B = IpAddress.parse("198.51.100.2");
    private static final IpAddress C = IpAddress.parse("192.0.2.3");
    private final DetectionRule rule = new MultiplePortsRule();
    private final RuleConfiguration defaults = new RuleConfigurationPolicy().createDefaults().stream()
            .filter(configuration -> MULTIPLE_PORTS.equals(configuration.ruleId())).findFirst().orElseThrow();

    private static RuleConfiguration settings(int threshold, int seconds) {
        return new RuleConfiguration(MULTIPLE_PORTS, true, Severity.LOW,
                new WindowParameters(threshold, Duration.ofSeconds(seconds)));
    }

    private static Event connection(long id, IpAddress source, IpAddress target, Integer port, Instant time) {
        return new Event(new UUID(0, id), EventKind.CONNECTION, "ufw", Optional.ofNullable(time),
                Optional.empty(), Optional.empty(), Optional.ofNullable(source), Optional.ofNullable(target),
                port == null ? OptionalInt.empty() : OptionalInt.of(port));
    }

    private static Event attempt(long id, int port, int seconds) {
        return connection(id, A, B, port, START.plusSeconds(seconds));
    }

    private static DetectionKey key(Event... events) {
        return DetectionKey.of(MULTIPLE_PORTS, Arrays.stream(events).map(Event::id).toList());
    }

    private static List<DetectionKey> keys(List<Detection> detections) {
        return detections.stream().map(Detection::key).toList();
    }

    @Test
    void usesSharedDefaultsAndDetectsAtTenthDistinctPort() {
        assertEquals(MULTIPLE_PORTS, rule.id());
        var events = IntStream.rangeClosed(1, 10).mapToObj(i -> attempt(i, i, 3 * i)).toList();
        assertTrue(rule.evaluate(events.subList(0, 9), defaults).isEmpty());
        var result = rule.evaluate(events.reversed(), defaults);
        assertEquals(List.of(key(events.toArray(Event[]::new))), keys(result));
        assertEquals(Optional.of(A), result.getFirst().sourceIp());
        assertEquals("Próby połączenia z wieloma portami", result.getFirst().threatName());
    }

    @Test
    void repeatedPortsDoNotAdvanceThresholdButAllAttemptsBelongToDetection() {
        var config = settings(3, 5);
        Event first = attempt(1, 80, 0);
        Event repeat = attempt(2, 80, 1);
        Event second = attempt(3, 443, 2);
        Event third = attempt(4, 22, 3);
        assertTrue(rule.evaluate(List.of(first, repeat, second), config).isEmpty());
        assertEquals(List.of(key(first, repeat, second, third)),
                keys(rule.evaluate(List.of(first, repeat, second, third), config)));
    }

    @Test
    void expiringOneOccurrenceKeepsThePortAndExcludesOnlyTheExpiredId() {
        Event expired = attempt(1, 80, 0);
        Event retained = attempt(2, 80, 1);
        Event last = attempt(3, 443, 6);
        assertEquals(List.of(key(retained, last)),
                keys(rule.evaluate(List.of(expired, retained, last), settings(2, 5))));
    }

    @Test
    void expiringLastOccurrenceRemovesPortUntilItAppearsAgain() {
        Event old = attempt(1, 80, 0);
        Event repeat = attempt(2, 80, 1);
        Event current = attempt(3, 443, 7);
        Event next = attempt(4, 80, 8);
        var config = settings(2, 5);
        assertTrue(rule.evaluate(List.of(old, repeat, current), config).isEmpty());
        assertEquals(List.of(key(current, next)), keys(rule.evaluate(List.of(old, repeat, current, next), config)));
    }

    @ParameterizedTest
    @CsvSource({"-1,1", "0,1", "1,0"})
    void includesExactTimeBoundaryAndBothPortExtremes(int nanos, int expected) {
        Event first = attempt(2, 1, 0);
        Event last = connection(1, A, B, 65535, START.plusSeconds(7).plusNanos(nanos));
        assertEquals(expected, rule.evaluate(List.of(last, first), settings(2, 7)).size());
    }

    @Test
    void separatesSourcesDestinationsAndDirectionsAndResetsOnlyMatchingPair() {
        Event ab = connection(1, A, B, 80, START);
        Event ac = connection(2, A, C, 81, START);
        Event cb = connection(3, C, B, 82, START);
        Event ba = connection(4, B, A, 83, START);
        Event abEnd = connection(5, A, B, 443, START);
        Event acEnd = connection(6, A, C, 443, START);
        Event cbEnd = connection(7, C, B, 443, START);
        Event baEnd = connection(8, B, A, 443, START);
        var config = settings(2, 1);
        assertTrue(rule.evaluate(List.of(ab, ac, cb, ba), config).isEmpty());
        var events = List.of(ab, ac, cb, ba, abEnd, acEnd, cbEnd, baEnd);
        var result = rule.evaluate(events, config);
        assertEquals(List.of(key(ab, abEnd), key(ac, acEnd), key(cb, cbEnd), key(ba, baEnd)), keys(result));
        assertEquals(result, rule.evaluate(events.reversed(), config));
        assertEquals(Optional.of(C), result.get(2).sourceIp());
    }

    @Test
    void startsFreshQueueAndCountersImmediatelyAfterDetection() {
        Event a = attempt(1, 80, 0);
        Event b = attempt(2, 443, 0);
        Event c = attempt(3, 443, 0);
        Event d = attempt(4, 443, 0);
        Event e = attempt(5, 80, 0);
        var result = rule.evaluate(List.of(d, b, e, c, a), settings(2, 1));
        assertEquals(List.of(key(a, b), key(c, d, e)), keys(result));
    }

    @Test
    void ordersByInstantThenCanonicalUuidTextAcrossSignedLongBoundary() {
        Event earlier = attempt(-1, 22, 0);
        Event first = attempt(1, 80, 1);
        Event second = attempt(Long.MAX_VALUE, 443, 1);
        Event third = attempt(Long.MIN_VALUE, 53, 1);
        var config = settings(3, 1);
        var result = rule.evaluate(List.of(third, first, earlier, second), config);
        assertEquals(List.of(key(earlier, first, second)), keys(result));
        assertEquals(result, rule.evaluate(List.of(second, earlier, third, first), config));
    }

    @Test
    void ignoresIncompleteConnectionsAndNonConnectionEvents() {
        var events = List.of(attempt(1, 80, 0), connection(2, null, B, 443, START),
                connection(3, A, null, 443, START), connection(4, A, B, null, START),
                connection(5, A, B, 443, null),
                new Event(new UUID(0, 6), EventKind.LOGIN, "openssh", Optional.of(START), Optional.empty(),
                        Optional.empty(), Optional.of(A), Optional.of(B), OptionalInt.empty()));
        assertTrue(rule.evaluate(events, settings(2, 1)).isEmpty());
        assertTrue(rule.evaluate(List.of(), defaults).isEmpty());
    }

    @Test
    void groupsEquivalentIpv6AddressesAndKeepsNoStateAcrossCalls() {
        var source = IpAddress.parse("2001:db8::1");
        var target = IpAddress.parse("2001:db8::2");
        Event first = connection(1, source, target, 22, START);
        Event last = connection(2, IpAddress.parse("2001:0DB8:0:0:0:0:0:1"), target, 80, START);
        var config = settings(2, 1);
        assertTrue(rule.evaluate(List.of(first), config).isEmpty());
        assertTrue(rule.evaluate(List.of(last), config).isEmpty());
        assertEquals(List.of(key(first, last)), keys(rule.evaluate(List.of(first, last), config)));
    }

    @Test
    void preservesInputAndReturnsImmutableSnapshot() {
        var original = List.of(attempt(2, 22, 1), attempt(1, 80, 0));
        var input = new ArrayList<>(original);
        var result = rule.evaluate(input, settings(2, 1));
        assertEquals(original, input);
        input.clear();
        assertEquals(1, result.size());
        assertThrows(UnsupportedOperationException.class, result::clear);
        assertThrows(UnsupportedOperationException.class, () -> result.getFirst().key().eventIds().clear());
    }

    @Test
    void disabledRuleSkipsMatchingSequence() {
        var disabled = new RuleConfiguration(MULTIPLE_PORTS, false, Severity.HIGH, settings(2, 1).parameters());
        assertTrue(rule.evaluate(List.of(attempt(1, 80, 0), attempt(2, 22, 0)), disabled).isEmpty());
    }

    @Test
    void rejectsWrongIdOrParameterTypeEvenForEmptyHistory() {
        var wrongId = new RuleConfiguration(FAILED_LOGIN, true, Severity.HIGH, defaults.parameters());
        var wrongType = new RuleConfiguration(MULTIPLE_PORTS, true, Severity.HIGH, new BlockedIpParameters(Set.of()));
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
