# Konfiguracja reguł i obsługa alertów

Moduły realizują logikę WF-05 i WF-08 oraz zapis alertów z WF-06.
Pracują synchronicznie i nie zależą od JavaFX. Testy integracyjne tworzą
`Detection` ręcznie i korzystają z `Alert.from`. Silnik analizy i strategie
wykrywania pozostają do zaimplementowania.

## Kontrakt integracyjny dla autorów

**Identyfikatory są robocze i wymagają potwierdzenia przez Konrada i Krzysztofa.**
Źródłem wartości jest [RuleConfigurationPolicy](../src/main/java/application/configuration/RuleConfigurationPolicy.java).
Przyszłe strategie powinny zwracać z `id()` odpowiednią stałą typu `RuleId`.
Zmiana wartości po zapisaniu danych wymaga uwzględnienia istniejących konfiguracji
i kluczy wykryć.

| Strategia | Stała w `RuleConfigurationPolicy` | Wartość | Parametry domyślne | Ważność |
|---|---|---|---|---|
| `FailedLoginRule` | `FAILED_LOGIN` | `failed-login` | `WindowParameters`, próg 5, okno 60 s | HIGH |
| `BlockedIpRule` | `BLOCKED_IP` | `blocked-ip` | `BlockedIpParameters`, 192.0.2.10 i 2001:db8::10 | HIGH |
| `MultiplePortsRule` | `MULTIPLE_PORTS` | `multiple-ports` | `WindowParameters`, próg 10, okno 30 s | MEDIUM |

Wszystkie trzy reguły są domyślnie aktywne. Przy starcie analizy należy raz
pobrać `loadActiveConfigurations()`. Tylko `Optional.empty()` pozwala skorzystać
z `policy.createDefaults()`. Obecna pusta lista oznacza wyłączenie wszystkich
reguł. Awaria odczytu przerywa operację. Dla statystyk pełną historię zwracają
`EventRepository.findAll()` i `AlertRepository.findAlerts(new AlertCriteria())`.

## Edycja i zapis ustawień

`RuleConfigurationService.loadAll()` zachowuje brak zapisu. Przykład zmienia
próg i zapisuje pełen zestaw we wskazanym pliku.

```java
import application.configuration.ConfigurationDraft;
import application.configuration.FieldError;
import application.configuration.RuleConfigurationPolicy;
import application.configuration.RuleConfigurationService;
import infrastructure.persistence.LocalRuleConfigurationRepository;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

class ConfigurationExample {
    List<FieldError> changeThreshold(Path file) {
        var policy = new RuleConfigurationPolicy();
        var service = new RuleConfigurationService(new LocalRuleConfigurationRepository(file), policy);
        var draft = ConfigurationDraft.from(service.loadAll().orElseGet(policy::createDefaults));
        draft.applyChanges(RuleConfigurationPolicy.FAILED_LOGIN, Map.of("threshold", "8"));
        return service.saveDraft(draft.snapshot());
    }
}
```

`fieldsFor` zwraca niezmienną mapę. Każda zmiana zastępuje mapę jednej reguły.
Migawka ma własną mapę zewnętrzną i może bezpiecznie współdzielić niezmienne
wartości wewnętrzne. Edycja obu kopii jest niezależna. Powtórzenie ID przy
`from` zgłasza `IllegalArgumentException` przed utratą danych. To samo dotyczy
próby edycji ID nieobecnego w kopii.

| Pole formularza | Akceptowane wartości |
|---|---|
| `enabled` | `true` lub `false` |
| `severity` | `LOW`, `MEDIUM`, `HIGH`, `CRITICAL` |
| `threshold` | 2–1000 dla reguł sekwencyjnych |
| `windowSeconds` | 1–3600 pełnych sekund dla reguł sekwencyjnych |
| `addresses` | Pusta lista albo literały IPv4 i IPv6 oddzielone przecinkami lub białymi znakami, maksymalnie 1024 różne adresy po normalizacji |

Polityka sprawdza również reguły wyłączone. Zgłasza błędy pól, brakujące
lub nieznane ID jako `ruleId` oraz niezgodny zestaw pól jako `parameters`.
Komunikaty nie przytaczają wpisanej wartości. Błędy walidacji blokują cały
zapis. Pusta lista z `saveDraft` potwierdza zatwierdzenie transakcji.
Przywrócenie ustawień początkowych polega na utworzeniu nowej kopii z
`createDefaults()`. Utrwalenie wymaga osobnego zapisu.

## Wspólna baza SQLite

Trzy lokalne repozytoria domyślnie otwierają `mini-siem.db` w katalogu roboczym.
Każdemu można przekazać tę samą ścieżkę `Path`. Testy korzystają z `@TempDir`.
Pakietowa klasa `SqliteDatabase` otwiera osobne połączenie na operację, włącza
klucze obce, obsługuje zatwierdzanie i wycofywanie transakcji. Błędy SQL
powodują `RepositoryException` z bezpiecznym `OperationError`. Każdy adapter
inicjuje własne tabele przez `CREATE TABLE IF NOT EXISTS`.

| Tabela | Pola i ograniczenia |
|---|---|
| [`events`](import-i-historia.md) | Dotychczasowy schemat, klucz główny `id` i unikalna para `file_sha256`, `line_number` |
| `rule_configurations` | Klucz główny `rule_id`, `enabled` jako 0 lub 1, `severity`, para `threshold` i `window_seconds` albo tekst `addresses` |
| `alerts` | Klucz główny `id`, `rule_id`, `event_ids`, `threat_name`, `description`, `detected_at`, `severity`, opcjonalne `source_ip`, `status`. Obowiązuje `UNIQUE(rule_id, event_ids)` |
| `alert_events` | Klucz główny `(alert_id, event_id)`. Klucz obcy `alert_id` wskazuje `alerts.id` |

`RuleConfigurationRepository.saveAll` przyjmuje wyłącznie `ValidatedRuleSettings`.
W jednej transakcji zastępuje wszystkie wiersze. Adresy są przechowywane jako
posortowane literały rozdzielone przecinkami. Pusty tekst oznacza pustą listę,
a SQL `NULL` w tej kolumnie oznacza regułę z oknem. Brak wierszy oznacza brak
zapisu. Odczyt sprawdza kompletność niepustego zestawu, identyfikatory i typy
parametrów przed odfiltrowaniem nieaktywnych reguł. Uszkodzonego zestawu
aplikacja nie zastępuje automatycznie ustawieniami domyślnymi.

## Deduplikacja i obsługa alertów

1. `findExistingKeys` zwraca część podanego zbioru kluczy już obecną w bazie.
   `DetectionKey` porządkuje unikalne UUID leksykograficznie według
   `UUID.toString()`. Kolumna `event_ids` zawiera te wartości małymi literami,
   z łącznikami, rozdzielone przecinkami bez spacji.
2. `saveNewBatch` zapisuje nowe alerty i ich powiązania w jednej transakcji.
   Wyłącznie konflikt pary `rule_id`, `event_ids` powoduje pominięcie wpisu.
   `AlertBatchResult` podaje rzeczywisty przyrost i duplikaty z etapu zapisu.
   Przyszły silnik osobno zliczy duplikaty wykryte wcześniej. Inne błędy,
   np. zajęty UUID dla nowego klucza lub awaria zapisu powiązania, wycofują partię.
3. `findAlerts` stosuje łącznie filtry ważności, ID reguły i czasu wykrycia.
   `detected_at` przechowuje tekst `Instant` w UTC z pełną precyzją. Porównania
   wykonuje Java po odtworzeniu czasu. Obie granice są włączne. Lista nie ma
   gwarantowanej kolejności ani stronicowania. Filtracja wymaga odczytu historii.
4. `findById` zwraca pusty wynik dla nieistniejącego alertu. Odczyt sprawdza
   zgodność powiązań w `alert_events` z kluczem. Niespójność oznacza błąd bazy.
   Zdarzenie ma niezależny cykl życia, więc `event_id` zachowuje UUID bez
   wymuszenia obecności w `events`. Brak zdarzenia w historii trafia do
   `missingIds`. Przy awarii `findByIds` serwis zachowuje alert i dołącza
   `relatedEventsError`. Awaria odczytu samego alertu propaguje wyjątek.
5. `markAsReviewed` warunkowo zmienia tylko `UNREVIEWED` na `REVIEWED`
   i odczytuje stan w tej samej transakcji. `UPDATED` zawiera potwierdzony alert.
   `ALREADY_REVIEWED` i `NOT_FOUND` nie zawierają alertu. Ponowienie zapisu
   tego samego klucza zachowuje pierwotne dane i status.
