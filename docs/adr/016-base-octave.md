# ADR 016: Bazowa oktawa

* **Stan:** Przyjęty
* **Data:** 2026-12-20
* **Osoby decyzyjne:** Emilia Bonk

## Kontekst
Struny harfy były strojone od C2 do C4 (`base_octave = 2`). Transpozycja oktawowa dawała zakresy C1–C3, C2–C4 i C3–C5, a razem z przełącznikami ±1 harfa grała od B0 do C#5 (MIDI 23–73).

Dźwięki harfy były bardzo niskie, i nastawione bliżej niższej połowy harfy klasycznej (ma ona zazywczaj zakres C1-G7 + uwzględnienie tonacji). Tym samym środkowe C harfy pedałowej to C4, nasze zaś w poprzedniej konfiguracji to C3.

Większość popluarnych utworów mieści się w zakresie C3–C5 i przy strunach C2–C4 wymagały transpozycji **+1**. Przy domyślnym ustawieniu harfy nie dało się więc zagrać żadnego z nich, a aplikacja przy każdym podpowiadała zmianę oktawy.

Zakres osiągalny przesuwamy o oktawę w górę, z C1–C5 na C2–C6. Do wyboru pozostaje sposób.

## Rozważane alternatywy
### Opcja A: Struny C2–C4, transpozycja {0, +1, +2}
* **Zalety:**
  * Bazowe strojenie strun i wartość `base_octave` się nie zmieniają.
* **Wady:**
  * Utwory z katalogu nadal wymagają transpozycji +1, więc nie rozwiązuje problemu.
  * Pole `octave_shift` ma w protokole zakres −1..+1. Zmiana jego znaczenia wymaga zmian w specyfikacji, kodekach i walidacji po obu stronach.
  * Wymaga zmian w `OctaveShift` i na ekranie „Harfa” w aplikacji.
  * Ustawienie domyślne jest skrajne: harfy nie da się przestroić w dół.

### Opcja B: Struny C3–C5, transpozycja {−1, 0, +1}
* **Zalety:**
  * Środkowe C zgadza się ze środkowym C klasycznej harfy (C4)
  * Wszystkie utwory z katalogu mieszczą się w zakresie strun bez transpozycji.
  * Protokół się nie zmienia. Pole `CONFIG_STATE.base_octave` już istnieje, zmienia się tylko jego wartość.
  * Ustawienie domyślne pozostaje środkowe, z oktawą zapasu w obie strony.
* **Wady:**
  * Zmienia się dźwięk każdej struny, więc trzeba zaktualizować stałe, testy, wektory testowe i dokumentację.

## Decyzja
Wybrano **Opcję B**. Tylko ona pozwala zagrać utwory z katalogu bez transpozycji, a przy tym nie zmienia formatu protokołu.

| Transpozycja | Zakres strun |
| :---: | :---: |
| −1 | C2–C4 |
| 0 | C3–C5 |
| +1 | C4–C6 |

Z przełącznikami ±1 harfa gra od B1 do C#6 (MIDI 35–85). Pełne tabele są w [note-mapping §2 i §5](../note-mapping.md).

## Konsekwencje
* `base_octave` ma wartość `3` w firmware STM32, w mocku ESP32 i w stanie domyślnym aplikacji.
* Protokół pozostaje w wersji 3.0. W wektorach testowych 2.0 i 3.0 oraz w przykładach specyfikacji zmieniły się wartości `base_octave` i `midi`, a nie format ramek.
* Harfa traci dźwięki od B0 do A#1 (MIDI 23–34), a zyskuje od D5 do C#6 (MIDI 74–85).
* Zestaw sampli `.wav` na urządzeniu musi obejmować B1–C#6. Przygotowanie brakujących plików to osobne zadanie.
* Aplikacja liczy dźwięki strun z `base_octave` odebranego w `CONFIG_STATE`, ale walidacja lekcji używa stałego zakresu B1–C#6. Harfa ze starszym firmware (`base_octave = 2`) połączy się i pokaże swoje strojenie, ale utwory będą na niej nadal wymagać transpozycji +1.
* Utwory z katalogu nadal mogą wymagać zmiany przełączników, zgodnie ze swoim strojeniem (`Song.tuningId`).
