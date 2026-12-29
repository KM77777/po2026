package application.importing;

import application.execution.OperationError;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Podsumowanie całej partii. Problemy z plikami nie zwiększają liczby błędnych rekordów. */
public record ImportResult(
        int savedCount,
        int invalidCount,
        List<ImportIssue> issues,
        Optional<OperationError> saveError
) {
    public ImportResult {
        issues = List.copyOf(issues);
        Objects.requireNonNull(saveError, "saveError");
        if (savedCount < 0 || (saveError.isPresent() && savedCount != 0)) {
            throw new IllegalArgumentException("Invalid saved count");
        }
        if (invalidCount != countInvalid(issues)) {
            throw new IllegalArgumentException("Invalid count must match record errors");
        }
    }

    static int countInvalid(List<ImportIssue> issues) {
        return Math.toIntExact(issues.stream().filter(ImportResult::isRecordError).count());
    }

    private static boolean isRecordError(ImportIssue issue) {
        return issue.kind() == ImportIssueKind.INVALID_RECORD;
    }

    public List<ImportIssue> recordErrors() {
        return issues.stream().filter(ImportResult::isRecordError).toList();
    }
}
