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

class FailedLoginRuleTest {
    private static final IpAddress A = IpAddress.parse("192.0.2.12");
    private static final IpAddress B = IpAddress.parse("2001:db8::4");
    private static final Instant START = Instant.parse("2026-12-01T10:00:00.123456789Z");
    private final DetectionRule rule = new FailedLoginRule();
    private final RuleConfiguration defaults = new RuleConfigurationPolicy().createDefaults().stream()
            .filter(configuration -> FAILED_LOGIN.equals(configuration.ruleId())).findFirst().orElseThrow();

    private static RuleConfiguration settings(int threshold, int seconds) {
        return new RuleConfiguration(FAILED_LOGIN, true, Severity.LOW,
                new WindowParameters(threshold, Duration.ofSeconds(seconds)));
    }

    private static Event login(long id, IpAddress source, Instant time, LoginOutcome outcome) {
        return new Event(new UUID(0, id), EventKind.LOGIN, "openssh", Optional.ofNullable(time),
                Optional.empty(), Optional.ofNullable(outcome), Optional.ofNullable(source),
                Optional.empty(), OptionalInt.empty());
    }

    private static Event failure(long id, IpAddress source, Instant time) {
        return login(id, source, time, LoginOutcome.FAILURE);
    }

    private static DetectionKey key(Event... events) {
        return DetectionKey.of(FAILED_LOGIN, Arrays.stream(events).map(Event::id).toList());
    }

    @ParameterizedTest
    @CsvSource({"0,0", "4,0", "5,1", "6,1", "10,2", "11,2"})
    void defaultThresholdProducesDisjointGroupsAtIdenticalTime(int count, int expected) {
        assertEquals(FAILED_LOGIN, rule.id());
        var events = IntStream.range(0, count).mapToObj(i -> failure(i, A, START)).toList();
        var result = rule.evaluate(events.reversed(), defaults);
        assertEquals(expected, result.size());
        for (int i = 0; i < expected; i++) {
            Detection detection = result.get(i);
            assertEquals(key(events.subList(i * 5, i * 5 + 5).toArray(Event[]::new)), detection.key());
            assertEquals(Optional.of(A), detection.sourceIp());
            assertEquals("Wielokrotne nieudane próby logowania", detection.threatName());
        }
    }

    @ParameterizedTest
    @CsvSource({"-1,1", "0,1", "1,0"})
    void includesExactConfiguredBoundaryWithNanosecondPrecision(int offset, int expected) {
        Event first = failure(3, A, START);
        Event last = failure(1, A, START.plusSeconds(7).plusNanos(offset));
        assertEquals(expected, rule.evaluate(List.of(last, first), settings(2, 7)).size());
    }

    @Test
    void slidesPastAllExpiredAttemptsButKeepsExactLowerBound() {
        Event first = failure(9, A, START.plusSeconds(2));
        Event second = failure(8, A, START.plusSeconds(11));
        Event third = failure(7, A, START.plusSeconds(12));
        Event fourth = failure(6, A, START.plusSeconds(12));
        var events = List.of(fourth, failure(1, A, START), third, first,
                failure(2, A, START.plusSeconds(2).minusNanos(1)), second);
        var result = rule.evaluate(events, settings(4, 10));
        assertEquals(List.of(key(first, second, third, fourth)), result.stream().map(Detection::key).toList());
    }

    @Test
    void ignoresSuccessIncompleteLoginsAndOtherKindsWithoutResetting() {
        Event first = failure(1, A, START);
        Event last = failure(7, A, START.plusSeconds(60));
        var events = List.of(first, login(2, A, START.plusSeconds(1), LoginOutcome.SUCCESS),
                login(3, A, START, null), failure(4, null, START), failure(5, A, null),
                new Event(new UUID(0, 6), EventKind.CONNECTION, "ufw", Optional.of(START),
                        Optional.empty(), Optional.empty(), Optional.of(A), Optional.of(B), OptionalInt.of(22)),
                last);
        var result = rule.evaluate(events, settings(2, 60));
        assertEquals(List.of(key(first, last)), result.stream().map(Detection::key).toList());
    }

    @Test
    void resetsOnlyTheMatchingSourceAndKeepsResultsIndependentOfInputOrder() {
        Event a1 = failure(5, A, START);
        Event b1 = failure(4, B, START.plusSeconds(1));
        Event a2 = failure(3, A, START.plusSeconds(2));
        Event a3 = failure(2, A, START.plusSeconds(3));
        Event b2 = failure(1, B, START.plusSeconds(4));
        List<Event> events = List.of(a1, b1, a2, a3, b2);
        var config = settings(2, 3);
        var result = rule.evaluate(events, config);
        assertEquals(List.of(key(a1, a2), key(b1, b2)), result.stream().map(Detection::key).toList());
        assertEquals(Optional.of(B), result.getLast().sourceIp());
        assertEquals(result, rule.evaluate(events.reversed(), config));
        assertEquals(result, rule.evaluate(List.of(b2, a3, a1, b1, a2), config));
        assertTrue(rule.evaluate(List.of(a1, b1), config).isEmpty());
    }

    @Test
    void breaksTiesByCanonicalUuidTextInsteadOfSignedLongOrder() {
        Event first = failure(1, A, START);
        Event second = failure(Long.MAX_VALUE, A, START);
        Event third = failure(Long.MIN_VALUE, A, START);
        var config = settings(2, 1);
        var result = rule.evaluate(List.of(third, first, second), config);
        assertEquals(List.of(key(first, second)), result.stream().map(Detection::key).toList());
        assertEquals(result, rule.evaluate(List.of(second, third, first), config));
    }

    @Test
    void preservesInputAndReturnsImmutableSnapshotEvenAtMinimumInstant() {
        var original = List.of(failure(1, A, Instant.MIN.plusNanos(1)), failure(2, A, Instant.MIN));
        var input = new ArrayList<>(original);
        var result = rule.evaluate(input, settings(2, 1));
        assertEquals(original, input);
        input.clear();
        assertEquals(1, result.size());
        assertThrows(UnsupportedOperationException.class, result::clear);
        assertThrows(UnsupportedOperationException.class, () -> result.getFirst().key().eventIds().clear());
    }

    @Test
    void disabledRuleReturnsNoDetections() {
        var disabled = new RuleConfiguration(FAILED_LOGIN, false, Severity.HIGH, settings(2, 1).parameters());
        assertTrue(rule.evaluate(List.of(failure(1, A, START), failure(2, A, START)), disabled).isEmpty());
    }

    @Test
    void rejectsWrongIdAndWrongParameterTypeEvenForEmptyHistory() {
        var wrongId = new RuleConfiguration(MULTIPLE_PORTS, true, Severity.HIGH, defaults.parameters());
        var wrongType = new RuleConfiguration(FAILED_LOGIN, true, Severity.HIGH, new BlockedIpParameters(Set.of()));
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
