package application.analysis;

import domain.Detection;
import domain.Event;
import domain.RuleConfiguration;
import domain.RuleId;
import java.util.List;

/** Strategia oceny historii zdarzeń bez zapisu alertów i bez stanu między analizami. */
public interface DetectionRule {
    /** Stabilny identyfikator łączący strategię z konfiguracją i kluczem wykrycia. */
    RuleId id();

    /**
     * Zwraca niezmienną listę wykryć bez modyfikowania wejścia. Pomija zdarzenia
     * bez wymaganych pól. Wyłączona reguła zwraca pustą listę.
     *
     * @throws IllegalArgumentException gdy identyfikator lub typ parametrów nie pasuje do reguły
     * @throws NullPointerException gdy argument lub element listy jest null
     */
    List<Detection> evaluate(List<Event> events, RuleConfiguration configuration);
}
