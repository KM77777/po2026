package application.configuration;

import java.util.List;
import java.util.Optional;

/** Walidacja udostępnia zatwierdzony zestaw albo co najmniej jeden błąd pola. */
public final class ValidationResult {
    private final Optional<ValidatedRuleSettings> settings;
    private final List<FieldError> errors;

    private ValidationResult(Optional<ValidatedRuleSettings> settings, List<FieldError> errors) {
        this.settings = settings;
        this.errors = errors;
    }

    public static ValidationResult valid(ValidatedRuleSettings settings) {
        return new ValidationResult(Optional.of(settings), List.of());
    }

    public static ValidationResult invalid(List<FieldError> errors) {
        List<FieldError> copy = List.copyOf(errors);
        if (copy.isEmpty()) {
            throw new IllegalArgumentException("At least one field error is required");
        }
        return new ValidationResult(Optional.empty(), copy);
    }

    public boolean isValid() {
        return settings.isPresent();
    }

    public Optional<ValidatedRuleSettings> settings() {
        return settings;
    }

    public List<FieldError> errors() {
        return errors;
    }
}
