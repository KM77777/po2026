package application.importing;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/** Otwiera plik raz. Po udanym otwarciu obowiązek zamknięcia źródła przejmuje klient. */
public final class LogFileReader {
    public LogSource open(Path file) throws IOException {
        return open(file, 1);
    }

    /** Numer w partii służy wyłącznie do bezpiecznej diagnostyki. */
    public LogSource open(Path file, int fileNumber) throws IOException {
        Objects.requireNonNull(file, "file");
        if (fileNumber < 1) {
            throw new IllegalArgumentException("File numbers start at 1");
        }
        InputStream input;
        try {
            input = Files.newInputStream(file);
        } catch (IOException | SecurityException ex) {
            throw new IOException("Cannot open log file");
        }
        try {
            return new LogSource(input, fileNumber);
        } catch (RuntimeException | Error ex) {
            try (input) {
                throw ex;
            }
        }
    }
}
