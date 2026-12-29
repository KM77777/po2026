package application.configuration;

import domain.RuleId;
import java.util.Objects;

/** Identyfikator pola oraz stały komunikat aplikacji bez odrzuconej wartości. */
public record FieldError(RuleId ruleId, String field, String message) {
    public FieldError {
        Objects.requireNonNull(ruleId, "ruleId");
        Objects.requireNonNull(field, "field");
        if (!field.matches("[a-zA-Z][a-zA-Z0-9]*")) {
            throw new IllegalArgumentException("Invalid field name");
        }
        Objects.requireNonNull(message, "message");
        if (message.isBlank() || message.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid validation message");
        }
    }
}
