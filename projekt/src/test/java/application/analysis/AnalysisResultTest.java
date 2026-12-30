package application.analysis;

import application.execution.OperationError;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static application.analysis.AnalysisOutcome.*;
import static org.junit.jupiter.api.Assertions.*;

class AnalysisResultTest {
    private static final Optional<OperationError> ERROR =
            Optional.of(new OperationError("Nie udało się zakończyć analizy."));

    @ParameterizedTest
    @CsvSource({"0, 0, 0", "5, 5, 0", "5, 0, 5", "5, 3, 2"})
    void completedPreservesCounts(long detections, int saved, long duplicates) {
        AnalysisResult result = new AnalysisResult(COMPLETED, detections, saved, duplicates, Optional.empty());

        assertEquals(COMPLETED, result.outcome());
        assertEquals(detections, result.detectionCount());
        assertEquals(saved, result.savedCount());
        assertEquals(duplicates, result.duplicateCount());
        assertTrue(result.error().isEmpty());
    }

    @Test
    void completedAcceptsMaximumCountsWhenBalanced() {
        assertDoesNotThrow(() -> new AnalysisResult(COMPLETED, Long.MAX_VALUE, Integer.MAX_VALUE,
                Long.MAX_VALUE - Integer.MAX_VALUE, Optional.empty()));
        assertDoesNotThrow(() -> new AnalysisResult(COMPLETED, Long.MAX_VALUE, 0, Long.MAX_VALUE, Optional.empty()));
    }

    @Test
    void completedRejectsSumBeyondLongRange() {
        assertThrows(IllegalArgumentException.class,
                () -> new AnalysisResult(COMPLETED, Long.MAX_VALUE, 1, Long.MAX_VALUE, Optional.empty()));
    }

    @ParameterizedTest
    @CsvSource({"5, 2, 2", "5, 3, 3", "0, 0, 1", "4294967296, 0, 0"})
    void completedRejectsUnbalancedCounts(long detections, int saved, long duplicates) {
        assertThrows(IllegalArgumentException.class,
                () -> new AnalysisResult(COMPLETED, detections, saved, duplicates, Optional.empty()));
    }

    @ParameterizedTest
    @CsvSource({"-1, 0, -1", "0, -1, 1", "0, 1, -1"})
    void rejectsNegativeCountsEvenWhenBalanced(long detections, int saved, long duplicates) {
        assertThrows(IllegalArgumentException.class,
                () -> new AnalysisResult(COMPLETED, detections, saved, duplicates, Optional.empty()));
    }

    @ParameterizedTest
    @EnumSource(value = AnalysisOutcome.class, names = {"NO_EVENTS", "NO_ACTIVE_RULES"})
    void skippedAnalysisRequiresAllCountsToBeZero(AnalysisOutcome outcome) {
        AnalysisResult result = new AnalysisResult(outcome, 0, 0, 0, Optional.empty());

        assertEquals(outcome, result.outcome());
        assertThrows(IllegalArgumentException.class, () -> new AnalysisResult(outcome, 1, 0, 0, Optional.empty()));
        assertThrows(IllegalArgumentException.class, () -> new AnalysisResult(outcome, 0, 1, 0, Optional.empty()));
        assertThrows(IllegalArgumentException.class, () -> new AnalysisResult(outcome, 0, 0, 1, Optional.empty()));
    }

    @ParameterizedTest
    @EnumSource(value = AnalysisOutcome.class, mode = EnumSource.Mode.EXCLUDE, names = "FAILED")
    void rejectsErrorUnlessAnalysisFailed(AnalysisOutcome outcome) {
        assertThrows(IllegalArgumentException.class, () -> new AnalysisResult(outcome, 0, 0, 0, ERROR));
    }

    @ParameterizedTest
    @CsvSource({"0, 0", "7, 0", "7, 3", "7, 7"})
    void failedPreservesKnownCountsAndError(long detections, long duplicates) {
        AnalysisResult result = new AnalysisResult(FAILED, detections, 0, duplicates, ERROR);

        assertEquals(FAILED, result.outcome());
        assertEquals(detections, result.detectionCount());
        assertEquals(0, result.savedCount());
        assertEquals(duplicates, result.duplicateCount());
        assertEquals(ERROR, result.error());
    }

    @ParameterizedTest
    @CsvSource({"1, 1, 0", "1, 0, 2", "0, 0, -1", "-1, 0, 0"})
    void failedRejectsInvalidCounts(long detections, int saved, long duplicates) {
        assertThrows(IllegalArgumentException.class,
                () -> new AnalysisResult(FAILED, detections, saved, duplicates, ERROR));
    }

    @Test
    void failedRequiresError() {
        assertThrows(IllegalArgumentException.class, () -> new AnalysisResult(FAILED, 0, 0, 0, Optional.empty()));
    }

    @Test
    void rejectsNullOutcome() {
        assertThrows(NullPointerException.class, () -> new AnalysisResult(null, 0, 0, 0, Optional.empty()));
    }

    @Test
    void rejectsNullErrorContainer() {
        assertThrows(NullPointerException.class, () -> new AnalysisResult(COMPLETED, 0, 0, 0, null));
    }
}
