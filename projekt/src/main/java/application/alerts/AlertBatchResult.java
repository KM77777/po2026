package application.alerts;

/** Przyrost historii oraz liczba konfliktów klucza wykrycia w zatwierdzonej partii. */
public record AlertBatchResult(int savedCount, int duplicateCount) {
    public AlertBatchResult {
        if (savedCount < 0 || duplicateCount < 0) {
            throw new IllegalArgumentException("Alert counts must be non-negative");
        }
    }
}
