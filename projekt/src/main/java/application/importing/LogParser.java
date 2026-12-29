package application.importing;

/** Strategia dla jednego formatu. Nie przejmuje własności źródła. */
public interface LogParser {
    /** Sprawdza cały wiersz bez zmiany pozycji źródła. */
    boolean matches(String sample);

    /** Zużywa najwyżej jeden wiersz, rozróżnia koniec, błąd danych i awarię odczytu. */
    ParseResult parseAndNormalizeNext(LogSource source);
}
