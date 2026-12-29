package application.importing;

import domain.Event;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/** Zdarzenie po pełnym odczycie pliku. Tożsamość w imporcie wyznaczają skrót i pozycja od 1. */
public record ImportRecord(Event event, String fileSha256, long lineNumber) {
    private static final Pattern SHA256 = Pattern.compile("[0-9a-fA-F]{64}");

    public ImportRecord {
        Objects.requireNonNull(event, "event");
        Objects.requireNonNull(fileSha256, "fileSha256");
        if (!SHA256.matcher(fileSha256).matches() || lineNumber < 1) {
            throw new IllegalArgumentException("Expected SHA-256 in hexadecimal and a positive line number");
        }
        fileSha256 = fileSha256.toLowerCase(Locale.ROOT);
    }
}
