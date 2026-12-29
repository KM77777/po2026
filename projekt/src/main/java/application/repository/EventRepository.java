package application.repository;

import application.alerts.RelatedEventsResult;
import application.history.EventQuery;
import application.importing.ImportRecord;
import domain.Event;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Operacje na trwałej historii. Argumenty i elementy kolekcji muszą być różne od null.
 * Odczyty zwracają niezmienne wyniki. Awarie zgłasza RepositoryException.
 */
public interface EventRepository {
    /** Atomowo dopisuje nowe pary (SHA-256, wiersz), zachowuje pierwotne UUID i zwraca przyrost. */
    int saveBatch(List<ImportRecord> records);

    /** Cała historia bez gwarancji kolejności. */
    List<Event> findAll();

    /** Rozdziela żądane identyfikatory na odnalezione zdarzenia i brakujące ID. */
    RelatedEventsResult findByIds(Set<UUID> ids);

    /** Zwraca zdarzenia spełniające wszystkie kryteria, w kolejności określonej zapytaniem. */
    List<Event> findEvents(EventQuery query);

    /** Pusty wynik oznacza brak zdarzenia po poprawnym odczycie. */
    Optional<Event> findById(UUID id);
}
