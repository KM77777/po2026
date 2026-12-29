package application.importing;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class LogSourceTest {
    @TempDir Path directory;
    private final LogFileReader reader = new LogFileReader();

    @Test
    void replaysSampleThenContinuesWithoutHashingTwice() throws Exception {
        Path file = Files.writeString(directory.resolve("test"), "ą\r\n\nż\rlast");
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
        try (LogSource source = reader.open(file, 2)) {
            assertEquals(2, source.fileNumber());
            assertEquals("ą", source.nextSampleLine().orElseThrow());
            assertEquals("", source.nextSampleLine().orElseThrow());
            assertEquals(0, source.lineNumber());
            assertThrows(IllegalStateException.class, source::fileSha256);
            int position = 0;
            for (String line : new String[]{"ą", "", "ż", "last"}) {
                assertEquals(line, source.readNextLine().orElseThrow());
                assertEquals(++position, source.lineNumber());
            }
            assertThrows(IllegalStateException.class, source::nextSampleLine);
            assertTrue(source.readNextLine().isEmpty());
            assertEquals(hash, source.fileSha256());
            assertTrue(source.readNextLine().isEmpty());
            assertEquals(4, source.lineNumber());
            assertEquals(hash, source.fileSha256());
        }
    }

    @Test
    void emptyFileHasDigestButNoLines() throws IOException {
        try (LogSource source = reader.open(Files.createFile(directory.resolve("empty")))) {
            assertTrue(source.nextSampleLine().isEmpty());
            assertTrue(source.readNextLine().isEmpty());
            assertEquals(0, source.lineNumber());
            assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", source.fileSha256());
        }
    }

    @Test
    void sampleCanReachEndAndClosePreventsReplay() throws IOException {
        LogSource source = reader.open(Files.writeString(directory.resolve("one"), "one\n"));
        try (source) {
            assertEquals("one", source.nextSampleLine().orElseThrow());
            assertTrue(source.nextSampleLine().isEmpty());
            assertEquals("one", source.readNextLine().orElseThrow());
            assertTrue(source.readNextLine().isEmpty());
        }
        assertThrows(IOException.class, source::readNextLine);
        source.close();
    }

    @Test
    void malformedUtf8FailsWithoutDigest() throws IOException {
        Path path = Files.write(directory.resolve("broken"), new byte[]{(byte) 0xff});
        try (LogSource source = reader.open(path)) {
            assertThrows(IOException.class, source::nextSampleLine);
            assertThrows(IOException.class, source::readNextLine);
            assertThrows(IllegalStateException.class, source::fileSha256);
        }
    }

    @Test
    void requiresAnInputStreamAndPositiveFileNumber() {
        assertThrows(NullPointerException.class, () -> new LogSource(null, 1));
        assertThrows(IllegalArgumentException.class, () -> new LogSource(InputStream.nullInputStream(), -1));
    }

    @Test
    void rejectsInvalidArgumentsAndHidesMissingPath() {
        Path missing = directory.resolve("private-name");
        assertThrows(NullPointerException.class, () -> reader.open(null));
        assertThrows(IllegalArgumentException.class, () -> reader.open(missing, 0));
        IOException failure = assertThrows(IOException.class, () -> reader.open(missing));
        assertFalse(failure.toString().contains("private-name"));
    }
}
