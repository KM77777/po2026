package application.analysis;

import application.execution.OperationError;
import java.util.Objects;
import java.util.Optional;

/**
 * Podsumowanie analizy. Liczba wykryć obejmuje wszystkie dopasowania przed deduplikacją.
 * Po błędzie zapisu pozostają znane wcześniej duplikaty i zero zapisanych alertów.
 */
public record AnalysisResult(
        AnalysisOutcome outcome,
        long detectionCount,
        int savedCount,
        long duplicateCount,
        Optional<OperationError> error
) {
    /**
     * @throws NullPointerException gdy outcome lub error jest null
     * @throws IllegalArgumentException gdy licznik jest ujemny lub dane są niespójne z wynikiem
     */
    public AnalysisResult {
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(error, "error");
        if (detectionCount < 0 || savedCount < 0 || duplicateCount < 0) {
            throw new IllegalArgumentException("Analysis counts must be non-negative");
        }
        if (error.isPresent() != (outcome == AnalysisOutcome.FAILED)) {
            throw new IllegalArgumentException("An error is required exactly when analysis fails");
        }

        boolean validCounts = switch (outcome) {
            case COMPLETED -> detectionCount - duplicateCount == savedCount;
            case NO_EVENTS, NO_ACTIVE_RULES -> detectionCount == 0 && savedCount == 0 && duplicateCount == 0;
            case FAILED -> savedCount == 0 && duplicateCount <= detectionCount;
        };
        if (!validCounts) {
            throw new IllegalArgumentException("Inconsistent counts for " + outcome);
        }
    }
}
