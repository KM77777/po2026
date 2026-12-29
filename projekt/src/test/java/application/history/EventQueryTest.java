package application.history;

import domain.Event;
import domain.EventKind;
import domain.IpAddress;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class EventQueryTest {
    private final Instant time = Instant.parse("2026-01-01T10:00:00.123456789Z");
    private final Event connection = new Event(UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff"),
            EventKind.CONNECTION, "ufw", Optional.of(time), Optional.of("UFW Block TCP"), Optional.empty(),
            Optional.of(IpAddress.parse("192.0.2.1")), Optional.of(IpAddress.parse("2001:db8::1")), OptionalInt.of(80));
    private final Event earlier = event(2, Optional.of(time.minusNanos(1)));
    private final Event same = event(1, Optional.of(time));
    private final Event unknown = event(3, Optional.empty());

    private Event event(long id, Optional<Instant> timestamp) {
        return new Event(new UUID(0, id), EventKind.LOGIN, "sshd", timestamp, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), OptionalInt.empty());
    }

    private EventQuery range(Instant from, Instant to) {
        return new EventQuery(Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.ofNullable(from), Optional.ofNullable(to), EventSort.TIME, false);
    }

    @ParameterizedTest
    @ValueSource(strings = {"FFFF-FF", " ufW ", "BLOCK tc", "192.0.", "2001:DB8::1"})
    void searchesNormalizedFields(String text) {
        EventQuery query = new EventQuery(Optional.of(text), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), EventSort.TIME, true);
        assertTrue(query.matches(connection));
        assertFalse(query.matches(unknown));
    }

    @Test
    void combinesFiltersAndIgnoresBlankText() {
        EventQuery query = new EventQuery(Optional.of(" "), Optional.of(EventKind.LOGIN), Optional.of("SSHd"),
                Optional.of(time), Optional.empty(), EventSort.SOURCE, false);
        assertTrue(query.matches(same));
        assertFalse(query.matches(connection));
        assertFalse(query.matches(earlier));
        assertFalse(query.matches(unknown));
        assertFalse(query.matches(new Event(UUID.randomUUID(), EventKind.LOGIN, "ssh", Optional.of(time),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), OptionalInt.empty())));
    }

    @Test
    void respectsInclusiveNanosecondBoundaries() {
        assertTrue(range(time, time).matches(connection));
        assertFalse(range(time, null).matches(earlier));
        assertFalse(range(null, time.minusNanos(1)).matches(connection));
        assertFalse(range(null, time).matches(unknown));
        assertTrue(new EventQuery().matches(unknown));
        assertThrows(IllegalArgumentException.class, () -> range(time, time.minusNanos(1)));
        assertThrows(NullPointerException.class, () -> new EventQuery().matches(null));
    }

    @Test
    void sortsMissingTimesLastAndBreaksTiesByCanonicalUuid() {
        List<Event> input = List.of(unknown, connection, earlier, same);
        assertEquals(List.of(same, connection, earlier, unknown), input.stream().sorted(new EventQuery().order()).toList());
        assertEquals(List.of(earlier, same, connection, unknown), input.stream().sorted(range(null, null).order()).toList());
    }

    @Test
    void sortsKindsAndSourcesByName() {
        EventQuery kind = new EventQuery(Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), EventSort.KIND, false);
        EventQuery source = new EventQuery(Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), EventSort.SOURCE, true);
        assertTrue(kind.order().compare(connection, earlier) < 0);
        assertTrue(source.order().compare(connection, earlier) < 0);
        assertTrue(source.order().compare(same, earlier) < 0);
    }
}
