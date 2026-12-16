# ADR 015: Szyfrowane połączenie BLE i potwierdzanie komend odpowiedzią ATT (protokół 3.0)

* **Stan:** Przyjęty
* **Data:** 2026-12-07
* **Osoby decyzyjne:** Emilia Bonk

## Kontekst
Protokół 2.0 ([ADR 007](007-ble-protocol.md), [ADR 010](010-ble-session-id-and-pause.md)) działa na nieszyfrowanym połączeniu. Komendy aplikacji trafiają na charakterystykę RX jako *Write Without Response* (ATT Write Command, `0x52`), a harfa potwierdza ich wykonanie własną ramką `ACK` (`0x10`) wysyłaną notyfikacją na TX. Z tego wynika cały mechanizm z §5.2 specyfikacji 2.0:
* aplikacja czeka 500 ms na `ACK` i retransmituje ramkę z tym samym `seq` (maks. 3 razy),
* harfa pamięta `sid`, `seq`, `type` i status ostatniej komendy, żeby nie wykonać retransmisji drugi raz (deduplikacja),
* `ACK` zajmuje miejsce w tym samym buforze notyfikacji co `STRING_EVENT`.

Problemy z tym podejściem:
* **Brak szyfrowania.** Każdy telefon w zasięgu może połączyć się z harfą, podsłuchać zdarzenia albo wysyłać komendy LED. Specyfikacja 2.0 (§1.4) i ADR 007 odkładały bonding do nowej wersji major.
* **Potwierdzenie zdublowane z warstwą łącza.** Warstwa łącza BLE gwarantuje dostarczenie Write Command, więc retransmisja na poziomie protokołu chroni wyłącznie przed zgubieniem `ACK` w buforze harfy. Kosztem jest pamięć stanu ostatniej komendy w firmware, zegary w aplikacji i osobne przypadki testowe.
* **ATT ma mechanizm, który robi to samo.** Na Write Request (`0x12`) serwer musi odpowiedzieć Write Response (`0x13`) albo Error Response z kodem błędu. Stos STM32WB55 pozwala oddać tę odpowiedź aplikacji firmware: atrybut rejestrowany z flagą `GATT_NOTIFY_WRITE_REQ_AND_WAIT_FOR_APPL_RESP` generuje zdarzenie `ACI_GATT_WRITE_PERMIT_REQ`, a firmware odpowiada wywołaniem `aci_gatt_write_resp()` z `Write_status` i `Error_Code`. Firmware może więc najpierw wykonać komendę, a dopiero potem odesłać jej wynik. Kody `0x80–0x9F` są w ATT zarezerwowane dla błędów aplikacji.

Usunięcie typu wiadomości `ACK` i zmiana sposobu zapisu na RX są niezgodne z 2.0, więc według §7 specyfikacji wymagają wersji major 3.0. Aplikacja nadal używa kodeka 2.0, a firmware STM32 jeszcze nie istnieje. Ten ADR opisuje kontrakt 3.0 i przygotowuje kodeki.

## Rozważane alternatywy

### 1. Bezpieczeństwo połączenia

#### Opcja A: Bez parowania (jak w 2.0)
* **Zalety:**
  * Brak systemowego okna parowania przy pierwszym połączeniu.
  * Brak zarządzania bondami w firmware.
* **Wady:**
  * Ruch jest jawny, a każdy telefon w zasięgu może sterować harfą.
  * Nie usuwa problemu odłożonego w ADR 007.

#### Opcja B: LE Secure Connections, metoda Just Works, z bondingiem
* **Zalety:**
  * Szyfrowanie AES-CCM z kluczem uzgodnionym przez ECDH (P-256). Bierny podsłuch nie pozwala odtworzyć klucza.
  * Harfa nie potrzebuje wyświetlacza ani klawiatury (IO capability `NoInputNoOutput`), co pasuje do obecnego sprzętu.
  * Bonding: parowanie raz, kolejne połączenia szyfrują się zapamiętanymi kluczami bez udziału użytkownika.
  * Standardowa obsługa po stronie Androida (systemowe okno potwierdzenia, `createBond()`).
* **Wady:**
  * Just Works nie chroni przed atakiem MITM w trakcie samego parowania.
  * Firmware musi zarządzać listą bondów w pamięci nieulotnej.
  * Utrata kluczy po jednej stronie wymaga ręcznego „zapomnienia” urządzenia w ustawieniach Bluetooth.

#### Opcja C: Szyfrowanie w warstwie protokołu
* **Zalety:**
  * Niezależne od stosu BLE.
* **Wady:**
  * Własna kryptografia w firmware, wymiana kluczy i miejsce w 15-bajtowym payloadzie. Dubluje to, co BLE robi standardowo.

### 2. Potwierdzanie komend

#### Opcja A: Ramka `ACK` przez notyfikację (jak w 2.0)
* **Zalety:**
  * Działa na każdym stosie BLE.
* **Wady:**
  * Retransmisje, deduplikacja i zegar 500 ms w aplikacji. Potwierdzenia konkurują o bufor notyfikacji ze zdarzeniami strun.

#### Opcja B: Write Request z automatyczną odpowiedzią stosu
* **Zalety:**
  * Zero kodu w firmware.
* **Wady:**
  * Write Response potwierdza tylko zapis do bazy atrybutów, a nie wykonanie komendy. Status (np. `INVALID_ARGUMENT`) i tak trzeba by przesłać osobną ramką.

#### Opcja C: Write Request z odpowiedzią generowaną przez firmware
* **Zalety:**
  * Jedna transakcja ATT przenosi komendę i wynik jej wykonania. Znika `ACK`, retransmisje i deduplikacja.
  * ATT pozwala na jedno niezakończone żądanie naraz, więc stop-and-wait wynika wprost z warstwy niżej.
  * Wynik trafia do aplikacji w callbacku zapisu (`onCharacteristicWrite`), a nie w strumieniu zdarzeń.
* **Wady:**
  * Status mieści się w jednym bajcie kodu błędu ATT, więc kody statusu są ograniczone do `0x00–0x1F`.
  * Kody `0x80–0x8F` pokrywają się z wewnętrznymi kodami stosu Androida (np. `0x85` = `GATT_ERROR`, 133). Aplikacja nie odróżni po samym kodzie błędu harfy od błędu lokalnego.
  * Firmware musi odpowiedzieć na każde żądanie. Brak odpowiedzi blokuje kolejne zapisy do czasu timeoutu ATT (30 s) albo rozłączenia.

### 3. Mapowanie statusów na kody ATT

#### Opcja A: Write Response dla `OK`, Error Response `0x80 + status` dla pozostałych
* **Zalety:**
  * Odwracalne bez tabeli: `status = kod − 0x80`. Obecne kody `0x01–0x08` dają `0x81–0x88`.
  * Nowe kody statusu z wersji minor mapują się automatycznie.
* **Wady:**
  * Ogranicza kody statusu do `0x00–0x1F`.

#### Opcja B: Jeden kod błędu ATT i szczegóły w ramce `ERROR`
* **Zalety:**
  * Kod ATT nie koliduje z kodami Androida, jeśli wybrać wartość spoza `0x80–0x8F`.
* **Wady:**
  * Wraca osobna ramka z wynikiem, czyli w praktyce `ACK` pod inną nazwą.

### 4. Identyfikator sesji w ramce (`sid` z ADR 010)

`sid` miał zatrzymać komendę przygotowaną w poprzedniej sesji i wysłaną z kolejki aplikacji po ponownym połączeniu. Żeby zadziałał, do harfy musiałaby dotrzeć ramka zakodowana w starej sesji. W 3.0 nie ma na to drogi:
* ramka nie przechodzi do kolejnego połączenia: stos BLE trzyma niewysłane pakiety w buforze danego połączenia i czyści go przy rozłączeniu, a każde połączenie szyfruje się nowym kluczem sesji,
* każde połączenie zaczyna się od `HELLO`, a komenda przed nim dostaje `NOT_READY`,
* po zerwaniu połączenia harfa kończy lekcję, więc stary `LESSON_STEP`, `LESSON_RESULT` albo `LESSON_PAUSE` bez nowego `LESSON_START` też dostaje `NOT_READY`,
* nie ma retransmisji, więc raz zakodowana ramka nie wychodzi drugi raz,
* aplikacja koduje ramkę w chwili wysyłki: `HarpSession.sendCommand` pod mutexem sprawdza lokalną generację sesji i dopiero potem wpisuje bieżący `sid`. Bajt w ramce zawsze równa się więc bieżącej sesji, a sprawdzenie `STALE_SESSION` w harfie nigdy się nie uruchamia.

#### Opcja A: Zostawić `sid` (jak w 2.0)
* **Zalety:**
  * Chroniłby przed błędem aplikacji, która koduje ramki z wyprzedzeniem i trzyma gotowe bajty w kolejce. Aplikacja HARFA tak nie działa.
  * Brak zmian w nagłówku względem 2.0.
* **Wady:**
  * Przy obecnej konstrukcji aplikacji bajt nigdy nie odrzuca komendy: jeśli zawiedzie lokalna generacja sesji, i tak zostanie wpisany bieżący `sid`.
  * Stan sesji w firmware, status `STALE_SESSION` i osobne przypadki testowe bez realnego scenariusza.

#### Opcja B: Usunąć `sid`, sesja = połączenie
* **Zalety:**
  * Prostszy nagłówek (4 B) i firmware bez stanu sesji.
  * Ochrona zostaje tam, gdzie faktycznie działa: w lokalnej generacji sesji aplikacji i w granicy połączenia BLE.
  * Payload rośnie do 16 B (dziś niewykorzystane, ale bez kosztu).
* **Wady:**
  * Zmiana nagłówka, który od 2.0 miał być zamrożony. Nikogo to nie dotyczy, bo do wykrycia niezgodnej wersji wystarcza bajt `ver`, a offsety `type` i `seq` są wspólne dla 1.0, 2.0 i 3.0.
  * Ponowny `HELLO` w tym samym połączeniu przestaje być sposobem na nową sesję.
  * Harfa nie rozpoznaje komend z poprzedniej sesji. Nie obniża to poziomu ochrony, bo w 2.0 też go nie zapewniała: komendę z poprzedniej sesji zatrzymuje lokalna generacja sesji w aplikacji i granica połączenia BLE, a `sid` przy kodowaniu w chwili wysyłki zawsze miał bieżącą wartość.

## Decyzja
Wybrano **opcję 1B**, **opcję 2C**, **opcję 3A** i **opcję 4B**. Protokół otrzymuje wersję **3.0**.

* **Parowanie:** LE Secure Connections, metoda Just Works (IO capability `NoInputNoOutput`), z bondingiem, klucz 16 B. Harfa odrzuca parowanie LE legacy (tryb Secure Connections Only) i przyjmuje parowanie zawsze, gdy nie ma aktywnego połączenia.
* **Szyfrowanie:** zapis na RX i zapis deskryptora CCCD charakterystyki TX wymagają szyfrowanego łącza. Notyfikacje TX są więc dostępne tylko na szyfrowanym łączu. Dostęp bez szyfrowania stos harfy odrzuca kodem ATT `0x05` (Insufficient Authentication) albo `0x0F` (Insufficient Encryption).
* **RX tylko przez Write Request:** charakterystyka RX ma wyłącznie właściwość *Write*. Harfa nie deklaruje *Write Without Response*. RX i TX zostają, TX dalej działa przez notyfikacje.
* **Odpowiedź generuje firmware** po przetworzeniu komendy: Write Response = `OK`, Error Response `0x80 + status` = komenda nie została wykonana. Kody statusu są ograniczone do `0x00–0x1F`.
* **Usunięcie `ACK`:** typ `0x10` jest wycofany i zarezerwowany na stałe. Znikają retransmisje (§5.2 w 2.0) i deduplikacja ostatniej komendy. Ramka `ERROR` zostaje, ale tylko dla niezgodnej wersji i spontanicznych awarii.
* **Usunięcie `sid`:** nagłówek ma postać `ver | type | seq | len` (4 B), payload maks. 16 B, ramka nadal maks. 20 B. Status `STALE_SESSION` (`0x08`) jest wycofany i zarezerwowany na stałe.
* **Sesja = połączenie BLE:** aplikacja nie wysyła `HELLO` po otrzymaniu `DEVICE_INFO` w tym samym połączeniu. Nowa sesja wymaga rozłączenia. Ponowienia `HELLO` w trakcie handshake są dozwolone.
* **Lokalna generacja sesji w aplikacji jest częścią kontraktu:** komenda dostaje generację w chwili utworzenia, a aplikacja odrzuca ją przy zmianie generacji w tej samej sekcji krytycznej, w której koduje i zapisuje ramkę.
* **Bez zmian:** formaty payloadów, kody typów pozostałych wiadomości, limit 20 bajtów. `seq` służy dalej do wykrywania luk w zdarzeniach harfy.

### Pytania otwarte

| Pytanie | Rozstrzygnięcie |
| :--- | :--- |
| **Parowanie tylko po wciśnięciu przycisku** | **Rozstrzygnięte: nie.** Harfa przyjmuje parowanie zawsze, gdy nie ma aktywnego połączenia. Sprzęt nie ma przycisku ([BOM](../bom.csv)), a przełączniki strojenia mają inną funkcję. Ryzyko jest akceptowalne: kto sparuje się z harfą, nie przejmie trwającego połączenia, a użytkownik potwierdza parowanie w systemowym oknie na własnym telefonie. |
| **Timeout zapisu** | **Rozstrzygnięte.** Harfa MUSI odpowiedzieć na Write Request w ciągu 100 ms (komendy tylko zmieniają stan, diody są odświeżane asynchronicznie). Aplikacja czeka na callback zapisu maks. 1 s. Po tym czasie uznaje połączenie za zerwane i rozłącza się. Nie ponawia komendy, bo ATT gwarantuje dostarczenie albo rozłączenie, a wiszące żądanie blokuje każdy kolejny zapis do czasu timeoutu ATT (30 s). |
| **Limit bondów** | **Rozstrzygnięte co do zasady, liczba w zadaniu firmware.** Harfa przechowuje co najmniej 4 bondy (kilka telefonów w domu). Przy pełnej liście przed nowym parowaniem usuwa bond najdawniej używany. Konkretna liczba zależy od miejsca w pamięci nieulotnej stosu STM32WB55 i zostanie ustalona przy implementacji firmware. |

Szczegóły są w [specyfikacji protokołu](../protocol/ble-protocol.md) (sekcje 1.4, 2, 3, 5, 6, 8, 9).

## Konsekwencje
* Specyfikacja `ble-protocol.md` przechodzi na 3.0. Wektory 3.0 są w `docs/protocol/test-vectors-v3.json`, kodeki w `firmware/protocol/v3/` (C) i `com.example.harpapp.protocol.v3` (Kotlin), z testami kontraktowymi opartymi na tym samym pliku.
* Kodek 2.0, `test-vectors.json` i ich testy zostają bez zmian, dopóki aplikacja i mock ESP32 nie przejdą na 3.0. Wtedy usuwa się je w osobnym zadaniu.
* Aplikacja 3.0 musi: przeprowadzić bonding przed handshake, zapisywać RX typem *Write With Response* (`WRITE_TYPE_DEFAULT`), mapować wynik `onCharacteristicWrite` na status i usunąć logikę `ACK`, retransmisji i 500-milisekundowego zegara.
* Kody `0x81–0x88` pokrywają się z wewnętrznymi kodami stosu Androida (`GATT_INTERNAL_ERROR` … `GATT_PENDING`). Aplikacja traktuje każdy błąd zapisu jako „komenda niewykonana” i dobiera reakcję tak, żeby była bezpieczna także wtedy, gdy kod pochodzi z lokalnego stosu (specyfikacja §6.3). Faktyczne kody zwracane przez Androida na prawdziwym sprzęcie trzeba sprawdzić przy podłączaniu 3.0 w aplikacji.
* Firmware musi rejestrować RX z flagą `GATT_NOTIFY_WRITE_REQ_AND_WAIT_FOR_APPL_RESP` i odpowiadać `aci_gatt_write_resp()` na każde `ACI_GATT_WRITE_PERMIT_REQ`, także dla ramek niepoprawnych. Znika pamięć ostatniej komendy.
* Aplikacja 2.0 nie porozumie się z harfą 3.0: jej Write Command zostanie odrzucony bez odpowiedzi, więc skończy się timeoutem `HELLO`. Aplikacja 3.0 rozpozna harfę 2.0 po bajcie `ver` w ramce `ERROR(UNSUPPORTED_VERSION)` (§7.2 specyfikacji). Jest to akceptowalne, bo firmware 2.0 działa tylko w mocku ESP32.
* Just Works nie chroni przed MITM w chwili parowania. Lepsza ochrona wymaga wyświetlacza lub przycisku na harfie i nowej decyzji.
* Aplikacja 3.0 nie wpisuje ani nie sprawdza `sid`. Lokalna generacja sesji (dziś `currentGeneration` w `HarpSession`) zostaje i musi mieć testy. Razem z granicą połączenia BLE chroni przed komendą z poprzedniej sesji, tak jak w 2.0.
* ADR 010 jest częściowo zastąpiony: pole `sid` i `STALE_SESSION` znikają, `LESSON_PAUSE` i lokalna generacja sesji obowiązują dalej. W ADR 001 wymóg „identyfikator sesji” zastąpiono „rozdzieleniem sesji”, które zapewniają granica połączenia i lokalna generacja sesji w aplikacji.
* Pozostała część ADR 007 (organizacja GATT, wersjonowanie) obowiązuje dalej.
