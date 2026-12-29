package application.repository;

import application.execution.OperationError;
import java.util.Objects;

/** Błąd operacji repozytorium. Do klienta trafia tylko bezpieczny komunikat aplikacji. */
public final class RepositoryException extends RuntimeException {
    private final OperationError error;

    public RepositoryException(OperationError error) {
        super(Objects.requireNonNull(error, "error").message());
        this.error = error;
    }

    public OperationError error() {
        return error;
    }
}
