package application.importing;

import domain.Event;
import domain.EventKind;
import domain.IpAddress;
import java.time.Instant;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Matcher;

/** Dwa warianty UFW. Opis powstaje wyłącznie z dozwolonej akcji i protokołu. */
public final class NetworkLogParser implements LogParser {
    private static final LogParsing UFW = new LogParsing(
            "kernel: ++\\[UFW ++(?<action>BLOCK|ALLOW)\\] ++SRC=(?<src>" + LogParsing.TOKEN + ")"
            + " ++DST=(?<dst>" + LogParsing.TOKEN + ") ++PROTO=(?<protocol>TCP|UDP)"
            + " ++SPT=(?<spt>[0-9]++) ++DPT=(?<dpt>[0-9]++)",
            NetworkLogParser::normalize);

    private static Supplier<Event> normalize(Matcher fields) {
        Instant time = LogParsing.time(fields);
        LogParsing.port(fields.group("spt"));
        int port = LogParsing.port(fields.group("dpt"));
        IpAddress source = IpAddress.parse(fields.group("src"));
        IpAddress destination = IpAddress.parse(fields.group("dst"));
        String description = "UFW " + fields.group("action") + " " + fields.group("protocol");
        return () -> new Event(UUID.randomUUID(), EventKind.CONNECTION, "ufw", Optional.of(time),
                Optional.of(description), Optional.empty(), Optional.of(source), Optional.of(destination),
                OptionalInt.of(port));
    }

    @Override
    public boolean matches(String sample) {
        return UFW.matches(sample);
    }

    @Override
    public ParseResult parseAndNormalizeNext(LogSource source) {
        return UFW.next(source);
    }
}
