package application.execution;

import java.util.Objects;

/** Jednowierszowy komunikat dla użytkownika. Klient przekazuje wyłącznie bezpieczny tekst aplikacji. */
public record OperationError(String message) {
    public OperationError {
        Objects.requireNonNull(message, "message");
        if (message.isBlank() || message.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Expected a non-blank message without control characters");
        }
    }
}
