package application.importing;

/** Rodzaj problemu i stały komunikat niezależny od treści logu i wyjątków I/O. */
public enum ImportIssueKind {
    INVALID_RECORD("Niepoprawny rekord."),
    FILE_READ_FAILURE("Nie udało się odczytać pliku."),
    UNSUPPORTED_FORMAT("Nieobsługiwany format pliku.");

    private final String message;

    ImportIssueKind(String message) {
        this.message = message;
    }

    public String message() {
        return message;
    }
}
