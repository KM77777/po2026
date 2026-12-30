# Moduł detekcji Mini SIEM

Moduł `application.analysis` analizuje na żądanie całą historię zdarzeń zapisaną w SQLite. Dla każdej nowej kombinacji reguły i zdarzeń zapisuje jeden alert. Kolejne uruchomienie na tej samej historii i z tymi samymi ustawieniami zachowuje poprzednie alerty i ich statusy.

Zakres obejmuje WF-03, WF-04 i WF-06 oraz współpracę z konfiguracją WF-05 i historią alertów WF-08. Import, edycja ustawień i oznaczanie alertów jako przeanalizowanych mają osobne punkty wejścia.

[Wymagania](wymagania.md) · [Architektura](architektura.md) · [Decyzje techniczne](decyzje-techniczne.md) · [Scenariusz analizy](scenariusz-analizy-zdarzen.md) · [Sekwencja analizy](../uml/02-sekwencja-analiza-zdarzen.puml) · [Diagram klas](../uml/03-diagram-klas.puml)

## Integracja dla Konrada

Przy składaniu aplikacji przekaż wszystkim trzem repozytoriom ścieżkę do tej samej bazy `mini-siem.db`. Importer powinien zapisywać do tej samej historii. Edytor konfiguracji i silnik powinny korzystać ze wspólnej instancji `RuleConfigurationPolicy` oraz tego samego repozytorium ustawień. W testach zastąp zegar systemowy przez `Clock.fixed()` z wybranym czasem i strefą.

Poniższy przykład pokazuje pojedyncze synchroniczne uruchomienie. W aplikacji z GUI utwórz zależności raz i zlecaj wywołanie `engine.analyze()` poza wątkiem JavaFX.

```java
import application.analysis.AnalysisResult;
import application.analysis.BlockedIpRule;
import application.analysis.DetectionEngine;
import application.analysis.FailedLoginRule;
import application.analysis.MultiplePortsRule;
import application.configuration.RuleConfigurationPolicy;
import infrastructure.persistence.LocalAlertRepository;
import infrastructure.persistence.LocalEventRepository;
import infrastructure.persistence.LocalRuleConfigurationRepository;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;

class DetectionExample {
    static AnalysisResult analyze(Path database) {
        var events = new LocalEventRepository(database);
        var alerts = new LocalAlertRepository(database);
        var configurations = new LocalRuleConfigurationRepository(database);
        var policy = new RuleConfigurationPolicy();
        var engine = new DetectionEngine(events, alerts, configurations, policy,
                List.of(new FailedLoginRule(), new BlockedIpRule(), new MultiplePortsRule()),
                Clock.systemUTC());
        return engine.analyze();
    }
}
```

### Interpretacja wyniku

Odczytaj `result.outcome()`. Rekord `AnalysisResult` udostępnia trzy nieujemne liczniki. `detectionCount()` typu `long` zlicza dopasowania przed deduplikacją, `savedCount()` typu `int` podaje potwierdzony przyrost historii alertów, a `duplicateCount()` typu `long` liczy pominięte powtórzenia.

| `AnalysisOutcome` | Niezmienniki | Reakcja wywołującego |
|---|---|---|
| `COMPLETED` | Brak błędu. Wykrycia są sumą zapisów i duplikatów. | Pokaż trzy liczniki. Zero wykryć oznacza, że ocena nie dała dopasowań. Same duplikaty również oznaczają sukces. |
| `NO_EVENTS` | Trzy zera, brak błędu. | Poinformuj o pustej historii i możliwości importu. |
| `NO_ACTIVE_RULES` | Trzy zera, brak błędu. | Poinformuj o wyłączonych regułach. Silnik pominął odczyt historii. |
| `FAILED` | Błąd obecny, zero zapisów, duplikatów najwyżej tyle co wykryć. | Wyświetl `result.error().orElseThrow().message()`. Liczniki obejmują tylko dane potwierdzone przed błędem. |

`outcome` i kontener `Optional<OperationError>` muszą być różne od `null`. Konstruktor zgłasza `NullPointerException` dla brakujących referencji i `IllegalArgumentException` dla niespójnych danych. Dla `COMPLETED` po sprawdzeniu nieujemności porównuje `detectionCount - duplicateCount == savedCount`. Różnica dwóch nieujemnych wartości `long` mieści się w tym typie nawet przy `Long.MAX_VALUE`.

### Planowane zadania w tle i odświeżanie

1. Kontroler zajmuje wspólny dla importu i analizy stan przez `OperationState.tryAcquire(ANALYSIS)`. Jeśli stan jest zajęty, informuje użytkownika i kończy obsługę żądania.
2. Przekazuje `engine::analyze` do `BackgroundTasks.trySubmit`. Jeśli przygotowanie lub przyjęcie zlecenia się nie uda, kontroler zwalnia otrzymany token i przywraca gotowość widoku.
3. Po przyjęciu zadania jeden callback w kolejce JavaFX zwalnia ten sam token przed prezentacją i przywraca gotowość. Rozróżnia zwrócony wynik `FAILED` i nieoczekiwany wyjątek zadania. W drugim przypadku pokazuje bezpieczny komunikat ogólny.
4. Tylko przy `savedCount() > 0` zleca przez `OpenDataViews.refreshAfterAnalysis()` niezależny odczyt otwartej listy alertów i dashboardu. Lista zachowuje filtry. Jeśli odczyt już trwa, po jego zakończeniu należy ponowić go raz z aktualnymi kryteriami. Obsłuż błędy prezentacji i obu odświeżeń osobno. Awaria widoku nie cofa zapisu ani nie uzasadnia ponowienia zapisu.

Te elementy warstwy wykonawczej i prezentacji są zaplanowane w UML. Obecny silnik jest synchroniczny i nie zarządza wątkami.

## Odpowiedzialności i zależności

| Typ w [pakiecie analizy](../src/main/java/application/analysis) | Odpowiedzialność |
|---|---|
| `DetectionRule` | Kontrakt strategii. `id()` zwraca stabilny `RuleId`. `evaluate(events, configuration)` zwraca niezmienną listę `Detection` bez zapisu i modyfikowania historii. |
| `FailedLoginRule` | Rozłączne sekwencje nieudanych logowań dla jednego IP źródła. |
| `BlockedIpRule` | Sprawdzenie obu adresów IP pojedynczego zdarzenia. |
| `MultiplePortsRule` | Wykrywanie różnych portów docelowych. Prywatny rekord `AddressPair` identyfikuje parę źródło–cel, a `PortWindow` utrzymuje kolejkę i liczebności portów. |
| `DetectionEngine` | Dobór strategii, koordynacja oceny, deduplikacja, tworzenie i zlecenie zapisu alertów. |
| `AnalysisOutcome` | Cztery rozłączne sposoby zakończenia analizy. |
| `AnalysisResult` | Niezmienne podsumowanie i walidacja spójności liczników z wynikiem i błędem. |

**Strategy i Dependency Injection.** Konstruktor przyjmuje kolejno `EventRepository`, `AlertRepository`, `RuleConfigurationRepository`, `RuleConfigurationPolicy`, `Collection<? extends DetectionRule>` i `Clock`. Zależności są prywatne i finalne. Silnik kopiuje strategie do niezmiennej mapy według `RuleId`. Wymaga co najmniej jednej strategii i odrzuca powtórzone identyfikatory (`IllegalArgumentException`), a także zależności, elementy i identyfikatory równe `null` (`NullPointerException`).

**SOLID i MVC.** Strategie odpowiadają za dopasowania, polityka za domyślne ustawienia i walidację, repozytoria za trwałość, a silnik za kolejność operacji. Wszystkie strategie realizują ten sam mały kontrakt i można je podmieniać bez zmiany algorytmu silnika. Nowa reguła wymaga również rejestracji, obsługi parametrów w polityce i trwałego zapisu konfiguracji. Silnik zależy od interfejsów repozytoriów. Konkretne adaptery SQLite wybiera kod składający aplikację. Domena i warstwa aplikacji nie importują JavaFX, więc ten sam wynik może obsłużyć także interfejs tekstowy.

## Algorytmy i ustawienia początkowe

Domyślnie wszystkie trzy reguły są aktywne. Źródłem wartości jest `RuleConfigurationPolicy.createDefaults()`.

| Identyfikator | Warunek domyślny | Ważność |
|---|---|---|
| `failed-login` | 5 nieudanych logowań w 60 s | `HIGH` |
| `blocked-ip` | Źródło lub cel to `192.0.2.10` albo `2001:db8::10` | `HIGH` |
| `multiple-ports` | 10 różnych portów docelowych w 30 s | `MEDIUM` |

**Blokowany adres.** Dla każdego zdarzenia strategia sprawdza obecne adresy w zbiorze. Trafienie po obu stronach daje jedno wykrycie z UUID zdarzenia. Czas ani port nie są wymagane. Alert zachowuje rzeczywisty adres źródła, o ile występuje, również gdy pasuje wyłącznie cel.

**Okna przesuwne.** Każda strategia sekwencyjna filtruje historię i sortuje własną listę rosnąco po `Instant`, a przy remisie leksykograficznie po `UUID.toString()`. Dla czasu `t` usuwa z kolejki danej grupy wpisy starsze niż `t − długość okna`, dodaje bieżące zdarzenie i sprawdza próg. Obie granice są włączone. Po wykryciu strategia opróżnia stan tylko tej grupy. Kolejne zdarzenie może rozpocząć nową sekwencję nawet przy identycznym czasie.

- `FailedLoginRule` wybiera `LOGIN` z `FAILURE`, czasem i źródłowym IP. Każde źródło ma osobną kolejkę. Udane logowanie nie zeruje okna. Po osiągnięciu progu do klucza trafiają UUID wszystkich prób w kolejce.
- `MultiplePortsRule` wybiera `CONNECTION` z czasem, oboma IP i portem docelowym. Osobną grupę tworzy każda uporządkowana para adresów. Mapa zlicza wystąpienia portu i usuwa go po wygaśnięciu ostatniej próby. Powtórzenie portu nie zwiększa liczby różnych portów, ale jego UUID pozostaje w kluczu, jeżeli próba nadal należy do okna.

### Koszt obliczeniowy

Niech `n` oznacza liczbę zdarzeń, `m` liczbę zdarzeń zakwalifikowanych do jednej strategii sekwencyjnej, a `d` liczbę wszystkich dopasowań. Przyjmujemy średnio stały koszt operacji na mapach i zbiorach haszujących dla kluczy stałej długości.

| Operacja | Czas | Pamięć |
|---|---|---|
| `BlockedIpRule` | Średnio `O(n)` przy gotowym zbiorze IP | `O(1)` poza wejściem i listą wyników |
| Każda reguła sekwencyjna | `O(n + m log m)` z sortowaniem | `O(m)` poza historią |
| Deduplikacja w pamięci | Średnio `O(d + k)`, gdzie `k` to łączna liczba UUID w kluczach | `O(d + k)` wraz z wynikami |

Każdy wpis trafia do kolejki raz i opuszcza ją najwyżej raz. Normalizacja `DetectionKey` sortuje UUID każdej sekwencji. Dzięki rozłączności okien po wykryciu łączny koszt tego sortowania mieści się w `O(m log m)`. Odczyty i zapisy SQLite zależą dodatkowo od wielkości bazy, indeksów i nośnika. `findExistingKeys` wykonuje jedno zapytanie przygotowane wielokrotnie, po jednym sprawdzeniu na unikalny klucz.

## Przebieg `DetectionEngine.analyze()`

1. Silnik raz wywołuje `loadActiveConfigurations()`. Tylko `Optional.empty()` oznacza brak zapisu i uruchamia `createDefaults()`. Po odfiltrowaniu wyłączonych reguł powstaje niezmienna migawka. Zapisana pusta lista daje `NO_ACTIVE_RULES`. Metoda `hasExpectedRules()` dotyczy pełnego zestawu, więc silnik nie sprawdza nią aktywnego podzbioru.
2. Przed pobraniem historii silnik sprawdza, czy każda aktywna konfiguracja ma inny identyfikator i przypisaną strategię. Następnie `EventRepository.findAll()` pobiera całą historię. Pusta lista daje `NO_EVENTS`.
3. Silnik przekazuje tę samą historię każdej aktywnej strategii, sprawdza zgodność identyfikatora wykrycia z regułą i sumuje rozmiary list w `long`. Kończy ocenę wszystkich reguł przed kontaktem z repozytorium alertów.
4. Po udanej ocenie przeprowadza deduplikację i ewentualny zapis opisane poniżej. Bez dopasowań zwraca `COMPLETED` z trzema zerami bez sprawdzania kluczy w bazie.

### Trzy etapy deduplikacji i atomowy zapis

`DetectionKey` składa się z `RuleId` oraz niepustej listy unikalnych UUID zdarzeń posortowanych według zapisu tekstowego. Nazwa, ważność, czas analizy i parametry reguły nie należą do klucza.

1. **Bieżąca partia.** Dla każdej listy wyników `buildDetectionKeys()` zachowuje pierwsze wykrycie dla klucza przez `putIfAbsent()`. Klucze różnych reguł są rozłączne. Różnica między liczbą dopasowań a liczbą unikalnych kluczy daje lokalne duplikaty.
2. **Historia.** `AlertRepository.findExistingKeys()` zwraca podzbiór już zapisanych kluczy. Silnik usuwa je z kandydatów. Liczba dopasowań pomniejszona o liczbę pozostałych kandydatów obejmuje oba dotychczasowe źródła duplikatów. Przy pustej partii silnik pomija zegar i zapis.
3. **Zapis.** `createAlerts()` pobiera jeden `clock.instant()` dla całej partii. `Alert.from(detection, severity, at)` przypisuje nowy UUID, ważność z konfiguracji właściwej reguły i status `UNREVIEWED`. Jedno wywołanie `saveNewBatch()` zapisuje alerty i powiązania w jednej transakcji. Konflikt `(rule_id, event_ids)` pomija rekord, także gdy klucz pojawił się po sprawdzeniu historii. Silnik bierze `savedCount` z `AlertBatchResult` i dodaje zwrócone `duplicateCount` do poprzednich duplikatów.

Przykład dla pięciu dopasowań z dwoma lokalnymi powtórzeniami, jednym istniejącym kluczem i jednym konfliktem podczas zapisu daje jeden zapis i cztery duplikaty.

### Awarie i trwałość

| Etap niepowodzenia | Wynik `FAILED` przy `savedCount = 0` |
|---|---|
| Odczyt konfiguracji, brak strategii, powtórzony aktywny identyfikator, odczyt historii lub odrzucenie parametrów przez regułę | Wszystkie liczniki zerowe. Błąd reguły odrzuca też wcześniejsze wyniki bieżącej oceny. |
| Odczyt kluczy | Wszystkie wykrycia i wyłącznie lokalne duplikaty. |
| Zapis | Wszystkie wykrycia i duplikaty ustalone przed zapisem. Repozytorium wycofuje partię przy błędzie transakcji. |

Silnik obsługuje `RepositoryException` przy operacjach repozytoriów i `IllegalArgumentException` z `evaluate()`. Zwraca stałe komunikaty `OperationError` bez treści logów i wyjątków SQL. Nieoczekiwany wyjątek, w tym `IllegalStateException` dla wykrycia z obcym `RuleId`, propaguje do wywołującego.

Ponowne otwarcie tego samego pliku SQLite zachowuje zdarzenia, konfigurację, alerty i powiązania. Zmiana samej ważności nie aktualizuje wcześniejszych alertów. Zmiana składu sekwencji może utworzyć nowy klucz. Istniejący alert zachowuje UUID, treść, czas i status, również `REVIEWED`. Deduplikacja importu działa osobno według skrótu całego pliku i numeru wiersza. Zmiana bajtów pliku może nadać wcześniejszym wierszom nowe UUID i wpłynąć na kolejną analizę.

## Testy i odtwarzanie wyników

Z katalogu `projekt/` uruchom `mvn clean test` na JDK 27. Wynik pełnego zestawu w etapie 6 wyniósł **381/381** bez pominięć. Moduł wniósł **103 przypadki testowe** liczone przez JUnit 5 wraz z wariantami parametryzowanymi. Pozostałe 278 przypadków należy do wcześniejszego zestawu projektu.

| Klasa testowa | Liczba | Sprawdzane zachowania |
|---|---:|---|
| `BlockedIpRuleTest` | 13 | Źródło i cel, pojedyncze trafienie dla obu stron, braki danych, IPv4 i IPv6. |
| `FailedLoginRuleTest` | 17 | Granice okna, remisy UUID, niezależność źródeł i rozłączne sekwencje. |
| `MultiplePortsRuleTest` | 16 | Różne porty, wygasanie powtórzeń, kierunek połączenia i reset grupy. |
| `AnalysisResultTest` | 29 | Cztery wartości `AnalysisOutcome`, niezmienniki, `null`, wartości graniczne i przepełnienie. |
| `DetectionEngineTest` | 20 | Dobór strategii, migawka, kolejność wywołań, trzy etapy deduplikacji, błędy i brak częściowego zapisu. |
| `DetectionEngineIntegrationTest` | 8 | Import, rzeczywiste reguły, konfiguracja, historia, ponowne otwarcie SQLite i próba wydajnościowa. |

[95 przypadków jednostkowych](../src/test/java/application/analysis) sprawdza kontrakt `DetectionRule` przez konkretne strategie oraz `AnalysisOutcome` przez wynik i silnik. [8 testów integracyjnych](../src/test/java/infrastructure/persistence/DetectionEngineIntegrationTest.java) używa `@TempDir`, `Clock.fixed()`, `LogImporter`, obu parserów, trzech lokalnych repozytoriów i rzeczywistego silnika. `RuleConfigurationService.saveDraft()` zapisuje zmiany przez tę samą politykę, z której korzysta silnik.

Pliki `sample-logs/auth.log` i `sample-logs/ufw.log` dają pięć zdarzeń i dwa trafienia `blocked-ip`. Ponowny import dopisuje zero zdarzeń, a następna analiza rozpoznaje dwa duplikaty. Dane syntetyczne sprawdzają też dokładne UUID powiązań, IP, czas, ważność, status początkowy, zmianę progów, okna i listy IP, wyłączanie reguł oraz pustą historię. Po oznaczeniu alertu jako `REVIEWED` test ponawia analizę, odtwarza repozytoria i silnik z tego samego pliku, a następnie sprawdza dane oraz powiązania przez `AlertService`.

### WNF-05 – próba z 10 000 zdarzeń

Generator tworzy 500 grup po 20 rekordów. Początki grup dzieli 120 sekund, więc okna nie łączą grup. Z góry ustalono następujące oczekiwania.

| Rekordy w grupie | Zdarzenia łącznie | Wykrycia łącznie |
|---|---:|---:|
| 5 nieudanych logowań z jednego IP | 2 500 | 500 |
| 10 połączeń z różnymi portami | 5 000 | 500 |
| 3 udane logowania z blokowanego IP | 1 500 | 1 500 |
| 2 zwykłe udane logowania | 1 000 | 0 |

Pierwsza analiza zapisała 2 500 alertów o różnych kluczach bez duplikatów. Ponowna analiza wykryła te same 2 500 dopasowań, pominęła 2 500 duplikatów i nie zapisała kolejnych alertów.

| Mierzona operacja | Pojedynczy pomiar z etapu 6 |
|---|---:|
| Import 10 000 zdarzeń | 902,737 ms |
| Pierwsza analiza z zapisem | 713,924 ms |
| Ponowna analiza | 385,290 ms |

`System.nanoTime()` mierzy osobno trzy wywołania. Generowanie plików i końcowe asercje odbywają się poza pomiarem. Wiersz `WNF-05` pojawia się w wyjściu testu i w raporcie XML w `target/surefire-reports/`.

**To pojedynczy pomiar, bez gwarancji czasu wykonania.** Wynik zależy m.in. od JVM, obciążenia i nośnika. Test ocenia poprawność liczników i danych bez limitu czasu. Silnik wczytuje całą historię i przechowuje wyniki do zakończenia oceny. Większe zbiory mogą zwiększyć zużycie pamięci i koszt sprawdzania kluczy. Próba potwierdza obsługę 10 000 rekordów. Responsywność JavaFX w ramach WNF-05 pozostaje do sprawdzenia po integracji z zadaniami w tle.
