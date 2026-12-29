package application.history;

import domain.Event;
import domain.EventKind;
import domain.IpAddress;
import java.time.Instant;
import java.util.Comparator;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/** Kryteria łączone koniunkcją. Pusty tekst i puste źródło wyłączają odpowiedni filtr. */
public record EventQuery(
        Optional<String> text,
        Optional<EventKind> kind,
        Optional<String> logSource,
        Optional<Instant> from,
        Optional<Instant> to,
        EventSort sort,
        boolean descending
) {
    public EventQuery {
        text = text.map(String::strip).filter(s -> !s.isEmpty()).map(EventQuery::searchTerm);
        logSource = logSource.map(String::strip).filter(s -> !s.isEmpty());
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(sort, "sort");
        if (from.isPresent() && to.isPresent() && from.get().isAfter(to.get())) {
            throw new IllegalArgumentException("Time range is reversed");
        }
    }

    /** Domyślna historia od najnowszego zdarzenia. */
    public EventQuery() {
        this(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                EventSort.TIME, true);
    }

    private static String searchTerm(String text) {
        if (text.contains(":")) {
            try {
                return IpAddress.parse(text).value();
            } catch (IllegalArgumentException ex) {
                // Fragment IPv6 lub zwykły tekst zawierający dwukropek.
            }
        }
        return text.toLowerCase(Locale.ROOT);
    }

    /** Granice są włączne. Aktywny filtr czasu wyklucza zdarzenie bez czasu. */
    public boolean matches(Event event) {
        Objects.requireNonNull(event, "event");
        if (kind.isPresent() && event.kind() != kind.get()) {
            return false;
        }
        if (logSource.isPresent() && !event.logSource().equalsIgnoreCase(logSource.get())) {
            return false;
        }
        if (from.isPresent() || to.isPresent()) {
            if (event.occurredAt().isEmpty()) {
                return false;
            }
            Instant time = event.occurredAt().get();
            if ((from.isPresent() && time.isBefore(from.get())) || (to.isPresent() && time.isAfter(to.get()))) {
                return false;
            }
        }
        if (text.isEmpty()) {
            return true;
        }
        String term = text.get();
        return event.id().toString().contains(term)
                || event.logSource().toLowerCase(Locale.ROOT).contains(term)
                || event.description().filter(s -> s.toLowerCase(Locale.ROOT).contains(term)).isPresent()
                || event.sourceIp().filter(ip -> ip.value().contains(term)).isPresent()
                || event.destinationIp().filter(ip -> ip.value().contains(term)).isPresent();
    }

    /** Przy sortowaniu czasowym braki są zawsze na końcu. Remisy rozstrzyga rosnący tekst UUID. */
    public Comparator<Event> order() {
        Comparator<Event> primary = switch (sort) {
            case TIME -> Comparator.comparing(event -> event.occurredAt().orElse(null),
                    Comparator.nullsLast(direction(Comparator.<Instant>naturalOrder())));
            case KIND -> direction(Comparator.comparing(event -> event.kind().name()));
            case SOURCE -> direction(Comparator.comparing(Event::logSource, String.CASE_INSENSITIVE_ORDER));
        };
        return primary.thenComparing(event -> event.id().toString());
    }

    private <T> Comparator<T> direction(Comparator<T> comparator) {
        return descending ? comparator.reversed() : comparator;
    }
}
