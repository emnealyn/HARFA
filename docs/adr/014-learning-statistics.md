# ADR 014: Statystyki postępów w trybie nauki

* **Stan:** Przyjęty
* **Data:** 2026-11-22
* **Osoby decyzyjne:** Alicja Kowalska

## Kontekst

HARFA powinna zachęcać użytkowników do regularnego powracania do trybu nauki
poprzez prezentowanie istotnych postępów w czasie. Istniejące dane
`song_progress` reprezentują wyłącznie bieżący stan możliwy do wznowienia dla
jednego utworu. Są nadpisywane przy zmianie postępu i mogą zostać usunięte,
gdy użytkownik rozpocznie lekcję innego utworu, dlatego nie mogą pełnić roli
historii nauki.

Model lekcji rozróżnia już poprawnie wykonane kroki, pomyłki i ukończenie
lekcji. Utwory mają również określony poziom trudności. Wartości te można
wykorzystać do tworzenia lokalnych statystyk postępów bez angażowania
referencyjnej ścieżki MIDI ani toru audio STM32.

## Relacja do wcześniejszych decyzji

Niniejszy ADR wprowadza osobną decyzję dotyczącą statystyk trybu nauki. Nie
modyfikuje ani nie zastępuje żadnego istniejącego ADR-a.

W szczególności jest zgodny z:

* [ADR 001: Granice odpowiedzialności STM32WB55 i aplikacji mobilnej](001-system-responsibilities.md),
  ponieważ statystyki nie zmieniają odpowiedzialności STM32WB55 za generowanie
  dźwięku instrumentu w czasie rzeczywistym;
* [ADR 012: Rola odtwarzania MIDI w aplikacji mobilnej](012-midi-playback-role.md),
  ponieważ odtwarzanie MIDI nie jest źródłem wyników nauki i nie wpływa na
  statystyki.

## Rozważane alternatywy

### Opcja A: Wyliczanie statystyk z `song_progress`

Wykorzystanie istniejącego rekordu postępu możliwego do wznowienia jako źródła
statystyk.

**Zalety:**

* brak nowej tabeli w bazie danych,
* mniejszy nakład implementacyjny.

**Wady:**

* wcześniejsze próby są nadpisywane,
* restart lub zmiana utworu może usunąć dane,
* nie można wiarygodnie policzyć kolejnych ukończeń,
* nie można odtworzyć czasu nauki ani historii aktywności.

### Opcja B: Przechowywanie historii prób lekcji

Utworzenie osobnego lokalnego rekordu dla każdej próby nauki i aktualizowanie
go podczas cyklu życia lekcji.

**Zalety:**

* zachowanie informacji o kolejnych próbach i ukończonych lekcjach,
* możliwość obliczania aktywnego czasu nauki i przyszłych podsumowań
  aktywności,
* rozdzielenie postępu możliwego do wznowienia od historii statystyk,
* działanie bez połączenia z internetem i bez backendu.

**Wady:**

* konieczność dodania nowej tabeli Room i migracji bazy,
* konieczność aktualizowania dwóch niezależnych obszarów podczas zmian
  cyklu życia lekcji.

### Opcja C: Wysyłanie statystyk nauki do backendu

Wysyłanie wyników lekcji i danych o aktywności do zewnętrznego serwisu
analitycznego.

**Zalety:**

* możliwość synchronizacji historii pomiędzy urządzeniami,
* możliwość tworzenia przyszłych funkcji opartych na koncie użytkownika.

**Wady:**

* konieczność przygotowania backendu i uzyskania zgody użytkownika,
* dodatkowe kwestie prywatności, połączenia i przechowywania danych,
* rozwiązanie nie jest wymagane dla obecnego celu UX.

## Decyzja

Wybrano **Opcję B: lokalne przechowywanie historii prób lekcji**.

Statystyki będą przechowywane w osobnej tabeli, niezależnej od
`song_progress`. Rekord historyczny będzie zawierał poziom trudności utworu
z momentu rozpoczęcia próby, aby późniejsze zmiany katalogu nie zmieniały
historycznych wyników.

### Definicje statystyk

* **Próba lekcji** rozpoczyna się, gdy użytkownik rozpocznie lekcję lub
  jawnie zrestartuje ją od początku.
* Wznowienie wstrzymanej lekcji kontynuuje tę samą próbę.
* **Poprawnie wykonany krok** to wynik `HIT` lub `COMPLETE` w modelu lekcji.
* **Pomyłka** to wynik `MISS`. Wyniki `IGNORED` nie są uwzględniane.
* Lekcja jest **ukończona**, gdy jej status zmieni się na `COMPLETED`.
* **Ukończone lekcje** oznaczają liczbę ukończonych prób.
* **Ukończone utwory** oznaczają liczbę unikalnych utworów, dla których
  ukończono co najmniej jedną próbę.
* **Dokładność** jest obliczana według wzoru:

  `poprawnie wykonane kroki / (poprawnie wykonane kroki + pomyłki)`

  Jeżeli nie ma żadnych zarejestrowanych prób, dokładność wynosi zero.
* **Aktywny czas nauki** jest mierzony wyłącznie wtedy, gdy lekcja jest
  w toku. Pauzy, utrata połączenia, opuszczenie ekranu lekcji i inne stany
  nieaktywne nie zwiększają tej wartości.
* Nieukończona próba zachowuje zarejestrowany czas nauki i wyniki. Nie jest
  uwzględniana jako ukończona lekcja ani ukończony utwór.
* Rozpoczęcie lekcji innego utworu lub restart od początku zamyka poprzednią
  nieukończoną próbę. W aplikacji nie mogą istnieć dwie aktywne próby.

Pierwsza wersja będzie udostępniać zbiorcze statystyki:

* ukończone lekcje,
* unikalne ukończone utwory,
* poprawnie wykonane kroki,
* pomyłki,
* dokładność,
* aktywny czas nauki,
* ukończone utwory pogrupowane według poziomu trudności.

Statystyki są lokalne i nie są wyliczane na podstawie zdarzeń odtwarzania MIDI.
Nie jest wymagana żadna zmiana protokołu BLE ani oprogramowania STM32.

### Prezentacja

Pełne statystyki będą prezentowane na osobnym ekranie **„Postępy”**.
Użytkownik przejdzie do niego z sekcji podsumowania na ekranie głównym.
W pierwszej wersji dolna nawigacja nie zostanie rozszerzona o dodatkową
pozycję.

Na ekranie utworu można w przyszłości dodać krótkie podsumowanie dotyczące
tego utworu, ale pierwsza wersja nie wymaga umieszczania pełnego widoku
statystyk na tym ekranie.

## Wymagania implementacyjne

* Należy użyć osobnej encji Room i DAO dla historii prób lekcji.
* Należy dodać migrację Room bez zmiany znaczenia istniejących rekordów
  `song_progress`.
* Pomiar czasu musi być testowalny poprzez wstrzykiwany zegar.
* Statystyki należy aktualizować przy rozpoczęciu lekcji, wynikach nut,
  pauzie, wznowieniu, utracie połączenia, ukończeniu, restarcie i zakończeniu
  sesji.
* Zbieranie statystyk nie może uruchamiać, zatrzymywać ani zmieniać
  odtwarzania MIDI.
* Statystyki nie mogą być wysyłane do STM32 ani dodawane do komunikatów BLE.
* Próby nieukończone i ukończone muszą być rozróżnialne w przechowywanych
  danych.

## Konsekwencje

* Statystyki nauki przetrwają zmiany bieżącego postępu możliwego do wznowienia.
* Kolejne próby i kolejne ukończenia będą mogły być reprezentowane poprawnie.
* Aplikacja będzie mogła prezentować motywujące informacje o postępach bez
  połączenia z siecią.
* Konieczne będzie dodanie migracji Room i komponentu śledzącego cykl życia
  lekcji.
* Pierwsza wersja nie obejmuje synchronizacji z kontem, zdalnej analityki,
  rankingów ani porównań społecznościowych.
