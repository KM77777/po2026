package application.alerts;

import domain.Event;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Każde żądane ID występuje raz, wśród znalezionych zdarzeń albo brakujących ID. */
public record RelatedEventsResult(List<Event> found, Set<UUID> missingIds) {
    public RelatedEventsResult {
        found = List.copyOf(found);
        missingIds = Set.copyOf(missingIds);
        Set<UUID> seen = new HashSet<>(missingIds);
        for (Event event : found) {
            if (!seen.add(event.id())) {
                throw new IllegalArgumentException("Duplicate or conflicting event ID");
            }
        }
    }
}
