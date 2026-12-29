package application.importing;

import domain.Event;
import domain.EventKind;
import domain.IpAddress;
import domain.LoginOutcome;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class LogParserTest {
    private static final String PREFIX = "2026-12-01T11:00:00.123456789+01:00  private-host ";
    private static final String LOGIN = PREFIX + "sshd[42]: Failed password for demo from 2001:db8::1 port 1 ssh2";
    private static final String NETWORK = PREFIX + "kernel: [UFW BLOCK] SRC=192.0.2.1 DST=2001:db8::2 PROTO=TCP SPT=1 DPT=65535";
    private final LogParser ssh = new SystemLogParser();
    private final LogParser ufw = new NetworkLogParser();

    private LogSource source(String input) {
        return new LogSource(new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)), 3);
    }

    @ParameterizedTest
    @CsvSource({"Failed password for demo, FAILURE", "Accepted password for demo, SUCCESS",
            "Failed password for invalid user demo, FAILURE"})
    void normalizesApprovedLoginVariants(String phrase, LoginOutcome expected) throws IOException {
        String line = LOGIN.replace("Failed password for demo", phrase);
        assertTrue(ssh.matches(line));
        assertFalse(ufw.matches(line));
        try (LogSource input = source(line + "\n" + line)) {
            Event event = ssh.parseAndNormalizeNext(input).event().orElseThrow();
            assertEquals(EventKind.LOGIN, event.kind());
            assertEquals("sshd", event.logSource());
            assertEquals(expected, event.loginOutcome().orElseThrow());
            assertEquals(IpAddress.parse("2001:db8::1"), event.sourceIp().orElseThrow());
            assertEquals(Instant.parse("2026-12-01T10:00:00.123456789Z"), event.occurredAt().orElseThrow());
            assertTrue(event.destinationIp().isEmpty());
            assertTrue(event.destinationPort().isEmpty());
            assertFalse(event.toString().contains("demo"));
            assertFalse(event.toString().contains("private-host"));
            assertNotEquals(event.id(), ssh.parseAndNormalizeNext(input).event().orElseThrow().id());
            assertEquals(ParseStatus.END_OF_INPUT, ssh.parseAndNormalizeNext(input).status());
        }
    }

    @ParameterizedTest
    @CsvSource({"BLOCK,TCP", "ALLOW,UDP"})
    void normalizesNetworkFields(String action, String protocol) throws IOException {
        String line = NETWORK.replace("BLOCK", action).replace("TCP", protocol);
        assertTrue(ufw.matches(line));
        assertFalse(ssh.matches(line));
        try (LogSource input = source(line)) {
            Event event = ufw.parseAndNormalizeNext(input).event().orElseThrow();
            assertEquals(EventKind.CONNECTION, event.kind());
            assertEquals("ufw", event.logSource());
            assertEquals("UFW " + action + " " + protocol, event.description().orElseThrow());
            assertEquals(IpAddress.parse("192.0.2.1"), event.sourceIp().orElseThrow());
            assertEquals(IpAddress.parse("2001:db8::2"), event.destinationIp().orElseThrow());
            assertEquals(65535, event.destinationPort().orElseThrow());
            assertTrue(event.loginOutcome().isEmpty());
            assertFalse(event.toString().contains("private-host"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-02-29T12:00:00Z", "2026-12-01T11:00Z", "2026-12-01T11:00:00",
            "2026-12-01T11:00:00.1234567890Z", "2026-12-01T11:00:00+19:00", "2026-12-01T24:00:00Z",
            "2026-12-01T11:00:00+01", "2026-12-01T11:00:00.Z"})
    void requiresStrictTimestamp(String time) {
        assertFalse(ssh.matches(time + LOGIN.substring(LOGIN.indexOf(' '))));
        assertFalse(ufw.matches(time + NETWORK.substring(NETWORK.indexOf(' '))));
    }

    @ParameterizedTest
    @CsvSource({"[42],[0]", "[42],[-2]", "port 1,port 0", "port 1,port 65536", "port 1,port 99999999999",
            "2001:db8::1,example.org", "demo,demo extra", "ssh2,ssh1", "password,publickey",
            "Failed password for demo,Accepted password for invalid user demo"})
    void refusesInvalidSshFields(String field, String replacement) throws IOException {
        checkInvalid(ssh, LOGIN.replace(field, replacement));
    }

    @ParameterizedTest
    @CsvSource({"SPT=1,SPT=0", "DPT=65535,DPT=65536", "DPT=65535,DPT=-1", "TCP,ICMP",
            "BLOCK,DROP", "192.0.2.1,192.0.2.256", "2001:db8::2,localhost", "SRC=,src="})
    void refusesInvalidNetworkFields(String field, String replacement) throws IOException {
        checkInvalid(ufw, NETWORK.replace(field, replacement));
    }

    private void checkInvalid(LogParser parser, String line) throws IOException {
        assertFalse(parser.matches(line));
        try (LogSource input = source("\n" + line)) {
            assertEquals(ParseStatus.INVALID_RECORD, parser.parseAndNormalizeNext(input).status());
            ImportIssue issue = parser.parseAndNormalizeNext(input).issue().orElseThrow();
            assertEquals(2, issue.recordNumber().orElseThrow());
            assertEquals("file-3", issue.source());
            assertFalse(issue.toString().contains("private-host"));
        }
    }

    @Test
    void refusesTrailingDataAndNonSpaceSeparators() {
        assertFalse(ssh.matches(LOGIN + " token=synthetic"));
        assertFalse(ufw.matches(NETWORK.replace(" DST", "\tDST")));
        assertFalse(ssh.matches(LOGIN.replace("demo", "a\u00a0b")));
        assertThrows(NullPointerException.class, () -> ssh.matches(null));
        assertThrows(NullPointerException.class, () -> ufw.parseAndNormalizeNext(null));
    }

    @Test
    void decodingFailureIsNotEndOfInputOrInvalidRecord() throws IOException {
        try (LogSource input = new LogSource(new ByteArrayInputStream(new byte[]{(byte) 0xff}), 2)) {
            ParseResult result = ssh.parseAndNormalizeNext(input);
            assertEquals(ParseStatus.READ_FAILURE, result.status());
            assertEquals("file-2", result.issue().orElseThrow().source());
        }
    }
}
