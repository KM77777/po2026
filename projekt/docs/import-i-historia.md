# Import i historia zdarzeń

Moduł realizuje logikę WF-01, WF-02 i WF-07. Obsługiwane formaty określają
[decyzje techniczne](decyzje-techniczne.md). Przebieg operacji przedstawia
[diagram sekwencji](../uml/02-sekwencja-import-logow.puml).

## Użycie z kodu Java

Poniższy fragment zakłada katalog roboczy `projekt/`. Konstruktor bez argumentów
otwiera lub tworzy w tym katalogu `mini-siem.db`. Testy przekazują osobną ścieżkę
do konstruktora `LocalEventRepository(Path)`.

```java
EventRepository events = new LocalEventRepository();
LogImporter importer = new LogImporter(events);
ImportResult result = importer.importFiles(List.of(
        Path.of("sample-logs/auth.log"), Path.of("sample-logs/ufw.log")));
List<Event> history = events.findEvents(new EventQuery());
```

W pustej bazie przykład zapisuje pięć zdarzeń. Ponowienie dla tych samych
bajtów daje `result.savedCount() == 0` i zachowuje wszystkie UUID.
Operacje są synchroniczne. Przyszły kontroler zleci je w tle.

## Odczyt i diagnostyka

1. `LogFileReader` otwiera plik raz. `LogSource` oblicza SHA-256 przed dekodowaniem
   UTF-8. Błędne kodowanie powoduje błąd odczytu. Próbka obejmuje wiersze
   do pierwszego pełnego dopasowania włącznie. Pierwszeństwo przy remisie
   ma wcześniejsza strategia z listy.
2. Parser otrzymuje próbkę od początku, po czym kontynuuje odczyt z tego samego
   strumienia. Pozycja parsera zaczyna się od zera i rośnie po każdym wydanym
   wierszu, również pustym. CRLF, LF i CR rozdzielają wiersze. Końcowy separator
   nie dodaje kolejnego pustego rekordu.
3. Obie strategie korzystają z `LogParsing` do walidacji próbki i rekordów.
   UUID powstaje po udanej walidacji przy parsowaniu. Źródłem zdarzenia jest
   `sshd` lub `ufw`. Opis UFW zawiera akcję i protokół. OpenSSH zachowuje wynik
   logowania i adres klienta. Nazwa konta, host, PID, port źródłowy i surowy tekst
   nie trafiają do historii ani diagnostyki.
4. `file-1`, `file-2` itd. oznaczają pozycje w wejściowej liście plików.
   `open(path)` domyślnie używa numeru 1. Numer błędnego wiersza jest obowiązkowy.
   Brak pasującego parsera dla niepustego pliku daje jeden problem formatu.
   Awaria odczytu lub zamknięcia odrzuca zdarzenia danego pliku. Wcześniej
   rozpoznane błędy rekordów pozostają w podsumowaniu.
5. Importer pomija zapis pustej partii. Dla pozostałych partii wywołuje
   `saveBatch` raz. Po błędzie zapisu zwraca zero zapisanych zdarzeń
   i bezpieczny `saveError`. Adapter używa stałych komunikatów bez szczegółów JDBC.

## Schemat SQLite

Adapter tworzy tabelę `events` w trybie `STRICT`. Definicja SQL jest w
[LocalEventRepository](../src/main/java/infrastructure/persistence/LocalEventRepository.java).
Opcjonalne wartości są przechowywane jako SQL `NULL`.

| Kolumna | Typ | Znaczenie |
|---|---|---|
| `id` | TEXT | Klucz główny, kanoniczny UUID zdarzenia |
| `kind`, `log_source` | TEXT | Wymagany rodzaj i źródło |
| `occurred_at` | TEXT | Opcjonalny `Instant` w UTC z zachowaniem nanosekund |
| `description`, `login_outcome` | TEXT | Opcjonalny opis i nazwa wyniku logowania |
| `source_ip`, `destination_ip` | TEXT | Opcjonalne adresy w zapisie `IpAddress` |
| `destination_port` | INTEGER | Opcjonalny port od 1 do 65535 |
| `file_sha256` | TEXT | 64 małe znaki szesnastkowe skrótu całego pliku |
| `line_number` | INTEGER | Dodatni numer fizycznego wiersza |

Ograniczenie `UNIQUE(file_sha256, line_number)` obejmuje także powtórzenia
w jednej partii. Tylko konflikt tej pary uruchamia `DO NOTHING`. Inny błąd,
np. zajęty UUID dla nowej pary, wycofuje transakcję. Zmiana nawet jednego
bajtu pliku zmienia tożsamość wszystkich jego wierszy. Dopisanie danych może
więc ponownie wprowadzić wcześniejsze zdarzenia do historii.

Każda operacja używa osobnego połączenia. `findByIds` odczytuje identyfikatory
w jednej transakcji przygotowanym zapytaniem po kluczu głównym. Zwraca
osobno znalezione zdarzenia i brakujące UUID. Z tych samych identyfikatorów korzysta
`AlertService`. [Konfiguracja i alerty](konfiguracja-i-alerty.md) opisuje pozostałe
tabele w tym samym pliku i sposób obsługi niedostępnych zdarzeń.

## Kryteria historii

- `EventQuery()` sortuje malejąco po czasie. Przy obu kierunkach sortowania
  czasowego zdarzenia bez czasu są na końcu. Pozostałe porządki używają nazwy
  rodzaju lub źródła. Remisy rozstrzyga rosnący tekst UUID.
- Wszystkie aktywne filtry obowiązują jednocześnie. Obie granice czasu są włączne.
  Można podać tylko jedną. Odwrócony zakres zgłasza `IllegalArgumentException`.
  Aktywny filtr czasu pomija zdarzenia bez czasu.
- Filtr źródła wymaga pełnej nazwy. Wyszukiwanie tekstowe sprawdza fragment
  UUID, źródła, opisu lub jednego z adresów. Wielkość liter nie ma znaczenia.
  Pełny adres IPv6 jest normalizowany. Puste kryteria tekstowe wyłączają filtr.
- `findEvents` korzysta z `matches` i `order` po odtworzeniu obiektów w pamięci.
  Zapewnia to porównywanie wartości `Instant` z pełną precyzją. Historia nie ma
  jeszcze stronicowania. Zużycie pamięci zależy od wielkości historii, partii
  i próbki, która dla nierozpoznanego pliku może objąć cały plik.
