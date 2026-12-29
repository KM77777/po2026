package application.importing;

import application.alerts.RelatedEventsResult;
import application.execution.OperationError;
import application.repository.RepositoryException;
import domain.Event;
import domain.EventKind;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ImportValuesTest {
    private final Event event = new Event(UUID.randomUUID(), EventKind.OTHER, "test", Optional.empty(),
            Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), OptionalInt.empty());
    private final ImportIssue invalid = new ImportIssue(1, OptionalLong.of(1), ImportIssueKind.INVALID_RECORD);
    private final ImportIssue failure = new ImportIssue(2, OptionalLong.empty(), ImportIssueKind.FILE_READ_FAILURE);

    @Test
    void validatesAndNormalizesIdentity() {
        String hash = "a".repeat(64);
        assertEquals(hash, new ImportRecord(event, "A".repeat(64), Long.MAX_VALUE).fileSha256());
        assertThrows(IllegalArgumentException.class, () -> new ImportRecord(event, hash, 0));
        assertThrows(IllegalArgumentException.class, () -> new ImportRecord(event, "g".repeat(64), 1));
        assertThrows(IllegalArgumentException.class, () -> new ImportRecord(event, hash.substring(1), 1));
        assertThrows(NullPointerException.class, () -> new ImportRecord(null, hash, 1));
    }

    @Test
    void copiesIssuesAndSelectsOnlyInvalidRecords() {
        List<ImportIssue> mutable = new ArrayList<>(List.of(invalid, failure));
        ImportResult result = new ImportResult(1, 1, mutable, Optional.empty());
        mutable.clear();
        assertEquals(List.of(invalid, failure), result.issues());
        assertEquals(List.of(invalid), result.recordErrors());
        assertThrows(UnsupportedOperationException.class, result.issues()::clear);
        assertThrows(UnsupportedOperationException.class, result.recordErrors()::clear);
    }

    @Test
    void rejectsInconsistentResults() {
        assertThrows(IllegalArgumentException.class, () -> new ImportResult(-1, 0, List.of(), Optional.empty()));
        assertThrows(IllegalArgumentException.class, () -> new ImportResult(0, 0, List.of(invalid), Optional.empty()));
        assertThrows(IllegalArgumentException.class, () -> new ImportResult(0, 1, List.of(failure), Optional.empty()));
        assertThrows(IllegalArgumentException.class, () -> new ImportResult(1, 0, List.of(),
                Optional.of(new OperationError("Failure"))));
        assertThrows(NullPointerException.class, () -> new ImportResult(0, 0, List.of(), null));
    }

    @Test
    void separatesFoundEventsAndMissingIds() {
        List<Event> found = new ArrayList<>(List.of(event));
        UUID missing = UUID.randomUUID();
        Set<UUID> ids = new HashSet<>(Set.of(missing));
        RelatedEventsResult result = new RelatedEventsResult(found, ids);
        found.clear();
        ids.clear();
        assertEquals(List.of(event), result.found());
        assertEquals(Set.of(missing), result.missingIds());
        assertThrows(UnsupportedOperationException.class, result.found()::clear);
        assertThrows(UnsupportedOperationException.class, result.missingIds()::clear);
        assertThrows(IllegalArgumentException.class, () -> new RelatedEventsResult(List.of(event), Set.of(event.id())));
        assertThrows(IllegalArgumentException.class, () -> new RelatedEventsResult(List.of(event, event), Set.of()));
    }

    @Test
    void repositoryProvidesOneSafeMessage() {
        OperationError error = new OperationError("Nie udało się zapisać zdarzeń.");
        RepositoryException failure = new RepositoryException(error);
        assertEquals(error, failure.error());
        assertEquals(error.message(), failure.getMessage());
        assertNull(failure.getCause());
        assertThrows(NullPointerException.class, () -> new RepositoryException(null));
        assertThrows(IllegalArgumentException.class, () -> new OperationError(" "));
        assertThrows(IllegalArgumentException.class, () -> new OperationError("one\ntwo"));
    }
}
