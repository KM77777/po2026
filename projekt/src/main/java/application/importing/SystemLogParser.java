package application.importing;

import domain.Event;
import domain.EventKind;
import domain.IpAddress;
import domain.LoginOutcome;
import java.time.Instant;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Matcher;

/** Trzy warianty OpenSSH. Konto, host, PID i port klienta nie trafiają do historii. */
public final class SystemLogParser implements LogParser {
    private static final LogParsing SSH = new LogParsing(
            "sshd\\[0*+[1-9][0-9]*+\\]: ++"
            + "(?:(?<failed>Failed) ++password ++for ++(?:invalid ++user ++)?|Accepted ++password ++for ++)"
            + LogParsing.TOKEN + " ++from ++(?<ip>" + LogParsing.TOKEN + ") ++port ++(?<port>[0-9]++) ++ssh2",
            SystemLogParser::normalize);

    private static Supplier<Event> normalize(Matcher fields) {
        Instant time = LogParsing.time(fields);
        LogParsing.port(fields.group("port"));
        IpAddress source = IpAddress.parse(fields.group("ip"));
        LoginOutcome outcome = fields.group("failed") == null ? LoginOutcome.SUCCESS : LoginOutcome.FAILURE;
        return () -> new Event(UUID.randomUUID(), EventKind.LOGIN, "sshd", Optional.of(time),
                Optional.empty(), Optional.of(outcome), Optional.of(source), Optional.empty(), OptionalInt.empty());
    }

    @Override
    public boolean matches(String sample) {
        return SSH.matches(sample);
    }

    @Override
    public ParseResult parseAndNormalizeNext(LogSource source) {
        return SSH.next(source);
    }
}
