package application.importing;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Jednokierunkowy odczyt UTF-8. Próbkę wolno pobierać tylko przed rozpoczęciem parsowania. */
public final class LogSource implements AutoCloseable {
    private final int fileNumber;
    private final List<String> sample = new ArrayList<>();
    private final BufferedReader reader;
    private final MessageDigest digest;
    private int replayIndex;
    private long lineNumber;
    private boolean parsing;
    private boolean closed;
    private boolean failed;
    private String sha256;

    LogSource(InputStream input, int fileNumber) {
        Objects.requireNonNull(input, "input");
        if (fileNumber < 1) {
            throw new IllegalArgumentException("File numbers start at 1");
        }
        this.fileNumber = fileNumber;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
        reader = new BufferedReader(new InputStreamReader(
                new DigestInputStream(input, digest), StandardCharsets.UTF_8.newDecoder()));
    }

    public int fileNumber() {
        return fileNumber;
    }

    /** Zapamiętuje każdy wiersz próbki, również pusty. Pusty Optional oznacza koniec. */
    public Optional<String> nextSampleLine() throws IOException {
        if (parsing) {
            throw new IllegalStateException("Parsing already started");
        }
        checkReadable();
        Optional<String> line = readLine();
        line.ifPresent(sample::add);
        return line;
    }

    /** Zaczyna od pierwszego wiersza próbki. Po awarii dalszy odczyt zgłasza IOException. */
    public Optional<String> readNextLine() throws IOException {
        checkReadable();
        parsing = true;
        Optional<String> line;
        if (replayIndex < sample.size()) {
            line = Optional.of(sample.get(replayIndex++));
            if (replayIndex == sample.size()) {
                sample.clear();
            }
        } else {
            line = readLine();
        }
        if (line.isPresent()) {
            lineNumber++;
        }
        return line;
    }

    private Optional<String> readLine() throws IOException {
        if (sha256 != null) {
            return Optional.empty();
        }
        try {
            String line = reader.readLine();
            if (line == null) {
                sha256 = HexFormat.of().formatHex(digest.digest());
            }
            return Optional.ofNullable(line);
        } catch (IOException ex) {
            failed = true;
            throw new IOException("Cannot read log file");
        }
    }

    private void checkReadable() throws IOException {
        if (closed || failed) {
            throw new IOException("Log source unavailable");
        }
    }

    /** Pozycja ostatniego wiersza wydanego parserowi, przed pierwszym odczytem zero. */
    public long lineNumber() {
        return lineNumber;
    }

    /** Skrót oryginalnych bajtów. Przed potwierdzeniem końca zgłasza IllegalStateException. */
    public String fileSha256() {
        if (sha256 == null) {
            throw new IllegalStateException("End of file not reached");
        }
        return sha256;
    }

    @Override
    public void close() throws IOException {
        closed = true;
        sample.clear();
        reader.close();
    }
}
