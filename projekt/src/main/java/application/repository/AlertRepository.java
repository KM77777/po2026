package application.repository;

import application.alerts.AlertBatchResult;
import application.alerts.AlertCriteria;
import application.alerts.ReviewResult;
import domain.Alert;
import domain.DetectionKey;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Trwała historia alertów. Argumenty i elementy kolekcji muszą być różne od null.
 * Odczyty zwracają niezmienne wyniki. Awarie zgłasza RepositoryException.
 */
public interface AlertRepository {
    /** Zwraca część podanego zbioru, która już występuje w historii. */
    Set<DetectionKey> findExistingKeys(Set<DetectionKey> keys);

    /** Atomowo dopisuje alerty i powiązania. Konflikt DetectionKey pozostawia zapis bez zmian. */
    AlertBatchResult saveNewBatch(List<Alert> alerts);

    /** Pobiera listę spełniającą wszystkie podane kryteria. */
    List<Alert> findAlerts(AlertCriteria criteria);

    /** Pusty Optional oznacza poprawny odczyt bez wskazanego alertu. */
    Optional<Alert> findById(UUID id);

    /** Atomowo zmienia tylko status, rozróżnia ponowienie i nieznane ID. */
    ReviewResult markAsReviewed(UUID id);
}
