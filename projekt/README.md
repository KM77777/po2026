
# Mini SIEM – System Wykrywania i Analizy Zagrożeń Bezpieczeństwa

## Autorzy

- Konrad Rzemieniec
- Krzysztof Mrowiec

## Informacje o projekcie

Projekt realizowany w ramach przedmiotu Programowanie Obiektowe na AGH.

Termin oddania: 27.01.2027.

## Opis projektu

Mini SIEM (Security Information and Event Management) to aplikacja
desktopowa służąca do analizy logów systemowych i sieciowych,
wykrywania podejrzanych aktywności oraz generowania alertów
bezpieczeństwa na podstawie konfigurowalnych reguł.

Celem projektu jest stworzenie uproszczonego systemu SIEM
z wykorzystaniem zasad programowania obiektowego.

## Zakres funkcjonalny

- Import logów systemowych i sieciowych.
- Parsowanie i normalizacja zdarzeń.
- Analiza zdarzeń bezpieczeństwa.
- Wykrywanie podejrzanych aktywności.
- Konfigurowalne reguły wykrywania zagrożeń.
- Generowanie alertów bezpieczeństwa.
- Przeglądanie historii zdarzeń i alertów.
- Filtrowanie i wyszukiwanie danych.
- Prezentacja statystyk bezpieczeństwa.
- Graficzny interfejs użytkownika.

## Technologie

- Java 27
- JavaFX
- SQLite przez JDBC (Xerial)
- Maven
- JUnit 5
- PlantUML
- Git i GitHub

## Docelowa struktura projektu

- `uml/` – diagramy projektowe PlantUML.
- `docs/` – dokumentacja techniczna.
- `src/main/java/` – kod źródłowy aplikacji.
- `src/main/resources/` – zasoby aplikacji.
- `src/test/java/` – testy jednostkowe.
- `sample-logs/` – przykładowe logi testowe.
- `AGENTS.md` – instrukcje dla agentów programistycznych.
- `pom.xml` – konfiguracja Maven.

## Organizacja pracy

Każdy autor pracuje na swoim istniejącym forku repozytorium `po2026`.
Gałąź `main` służy do realizacji laboratoriów. Mini SIEM rozwijamy
wyłącznie na gałęzi `mini-siem`. Pracujemy na niej bezpośrednio,
bez osobnych gałęzi zadaniowych. Pull Requesty przy realizacji zadań
projektowych są opcjonalne.

Przed rozpoczęciem pracy synchronizujemy zmiany między forkami
w uzgodniony sposób. Aby ograniczyć konflikty, uzgadniamy zmiany
we współdzielonych klasach i kontraktach. Stosujemy czytelne
komunikaty commitów zgodnie z [AGENTS.md](AGENTS.md#9-git-i-github).

Wszystkie zmiany projektowe wprowadzamy wyłącznie w katalogu `projekt/`.
Nie modyfikujemy katalogu `lab/` ani nie wysyłamy zmian projektowych
do repozytorium prowadzącego.

Bez wyraźnego polecenia użytkownika Codex nie może tworzyć nowych
gałęzi ani wykonywać `commit`, `push` lub `merge`.

## Dokumentacja UML

Diagramy tworzone są tekstowo w PlantUML, w następującej kolejności:

1. Diagram przypadków użycia.
2. Diagramy sekwencji.
3. Diagram klas.
4. Diagram obiektów (opcjonalnie).

Diagramy są aktualizowane podczas rozwoju aplikacji.

## Uruchomienie testów

Z katalogu `projekt/` przy użyciu JDK 27 i Maven wykonaj

```shell
mvn clean test
```

Testy integracyjne korzystają z izolowanych baz tymczasowych. Sprawdzają
między innymi import [OpenSSH](sample-logs/auth.log) i [UFW](sample-logs/ufw.log),
ponowny import 10 000 zdarzeń, wycofanie transakcji po błędzie, trwałość
ustawień oraz zachowanie statusu alertu po próbie zapisu duplikatu.

## Status projektu

Zaimplementowano model domenowy, odczyt i normalizację logów OpenSSH i UFW,
atomowy zapis do SQLite oraz wyszukiwanie, filtrowanie i sortowanie historii
zdarzeń. [Opis modułu i schemat bazy](docs/import-i-historia.md) zawierają
przykład użycia z kodu Java.

Działają również edycja i walidacja konfiguracji trzech reguł, zapis
ustawień, deduplikacja alertów, filtrowanie, odczyt szczegółów i oznaczanie
alertów jako przeanalizowanych. Trzy repozytoria korzystają z jednego pliku
`mini-siem.db`. [Konfiguracja i alerty](docs/konfiguracja-i-alerty.md)
opisuje schemat bazy i robocze identyfikatory reguł do potwierdzenia przez autorów.

Do wykonania pozostają reguły wykrywania, silnik analizy, statystyki,
zadania w tle i interfejs JavaFX. Testy tworzą wykrycia ręcznie.
Projekt nie generuje jeszcze alertów automatycznie z logów.
