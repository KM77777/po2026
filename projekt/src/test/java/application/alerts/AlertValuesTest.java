package application.alerts;

import application.execution.OperationError;
import domain.Alert;
import domain.Detection;
import domain.DetectionKey;
import domain.RuleId;
import domain.Severity;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AlertValuesTest {
    private final UUID event = UUID.randomUUID();
    private final RuleId rule = new RuleId("blocked-ip");
    private final Instant time = Instant.parse("2026-01-02T03:04:05.123456789Z");
    private final Alert alert = Alert.from(new Detection(DetectionKey.of(rule, List.of(event)),
            "Test", "Test description", Optional.empty()), Severity.HIGH, time);

    private AlertCriteria criteria(Severity severity, RuleId ruleId, Instant from, Instant to) {
        return new AlertCriteria(Optional.ofNullable(severity), Optional.ofNullable(ruleId),
                Optional.ofNullable(from), Optional.ofNullable(to));
    }

    @Test
    void combinesRuleSeverityAndInclusiveTimeBounds() {
        assertTrue(new AlertCriteria().matches(alert));
        assertTrue(criteria(Severity.HIGH, rule, time, time).matches(alert));
        assertFalse(criteria(Severity.LOW, rule, time, time).matches(alert));
        assertFalse(criteria(Severity.HIGH, new RuleId("other"), time, time).matches(alert));
        assertFalse(criteria(null, null, time.plusNanos(1), null).matches(alert));
        assertFalse(criteria(null, null, null, time.minusNanos(1)).matches(alert));
        assertThrows(IllegalArgumentException.class, () -> criteria(null, null, time, time.minusNanos(1)));
        assertThrows(NullPointerException.class, () -> new AlertCriteria().matches(null));
        assertThrows(NullPointerException.class, () -> new AlertCriteria(null, Optional.empty(),
                Optional.empty(), Optional.empty()));
    }

    @Test
    void requiresExactlyOneOutcomeForAllLinkedIds() {
        var missing = Optional.of(new RelatedEventsResult(List.of(), Set.of(event)));
        var error = Optional.of(new OperationError("Błąd odczytu."));
        assertEquals(missing, new AlertDetails(alert, missing, Optional.empty()).relatedEvents());
        assertEquals(error, new AlertDetails(alert, Optional.empty(), error).relatedEventsError());
        assertThrows(IllegalArgumentException.class, () -> new AlertDetails(alert, missing, error));
        assertThrows(IllegalArgumentException.class, () -> new AlertDetails(alert, Optional.empty(), Optional.empty()));
        assertThrows(NullPointerException.class, () -> new AlertDetails(null, missing, Optional.empty()));
        assertThrows(IllegalArgumentException.class, () -> new AlertDetails(alert,
                Optional.of(new RelatedEventsResult(List.of(), Set.of(UUID.randomUUID()))), Optional.empty()));
    }

    @Test
    void batchCountsCannotBeNegative() {
        assertEquals(0, new AlertBatchResult(0, 0).duplicateCount());
        assertThrows(IllegalArgumentException.class, () -> new AlertBatchResult(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> new AlertBatchResult(0, -1));
    }

    @Test
    void onlyReviewedAlertCanBeReturnedAfterUpdate() {
        assertThrows(NullPointerException.class, () -> ReviewResult.updated(null));
        assertThrows(IllegalArgumentException.class, () -> ReviewResult.updated(alert));
        var result = ReviewResult.updated(alert.asReviewed());
        assertEquals(ReviewStatus.UPDATED, result.status());
        assertEquals(Optional.of(alert.asReviewed()), result.alert());
        assertEquals(ReviewStatus.ALREADY_REVIEWED, ReviewResult.alreadyReviewed().status());
        assertTrue(ReviewResult.alreadyReviewed().alert().isEmpty());
        assertEquals(ReviewStatus.NOT_FOUND, ReviewResult.notFound().status());
        assertTrue(ReviewResult.notFound().alert().isEmpty());
    }
}
