# Protokół komunikacji BLE: Harfa ↔ Aplikacja mobilna

* **Wersja protokołu:** 3.0
* **Data:** 2026-12-07
* **Powiązane dokumenty:** [ADR 007](../adr/007-ble-protocol.md), [ADR 010](../adr/010-ble-session-id-and-pause.md), [ADR 015](../adr/015-ble-pairing-and-att-confirmations.md), [Mapowanie strun](../note-mapping.md), [Specyfikacja techniczna](../specification.md)

Dokument definiuje kontrakt komunikacyjny pomiędzy harfą (firmware STM32WB55) a aplikacją mobilną. Opis jest **niezależny od implementacji**: nie zakłada języka programowania, biblioteki BLE ani konkretnego mikrokontrolera. Obie strony implementują protokół wyłącznie na podstawie tego dokumentu oraz pliku wektorów testowych (sekcja 10).

Słowa **MUSI**, **NIE MOŻE**, **POWINIEN** i **MOŻE** oznaczają odpowiednio wymaganie bezwzględne, zakaz, zalecenie oraz opcję.

Terminologia:
- **Harfa** – instrument (peryferium BLE, serwer GATT).
- **Aplikacja** – aplikacja mobilna (central BLE, klient GATT).
- **Ramka** – pojedyncza wiadomość protokołu.
- **Komenda** – ramka wysyłana przez aplikację do harfy.
- **Zdarzenie** – ramka wysyłana przez harfę do aplikacji.
- **Write Request** / **Write Response** – żądanie zapisu ATT (`0x12`) i odpowiedź potwierdzająca (`0x13`).
- **Błąd ATT** – odpowiedź ATT Error Response (`0x01`) na Write Request, z jednobajtowym kodem błędu.

---

## 1. Warstwa BLE (GATT)

### 1.1 Usługa i charakterystyki

Harfa udostępnia jedną dedykowaną usługę GATT z dwiema charakterystykami:

| Element | UUID | Właściwości | Uprawnienia | Kierunek |
| :--- | :--- | :--- | :--- | :--- |
| Usługa **HARFA** | `3CFB0001-6F66-44DE-A34A-0BCE651D326C` | – | – | – |
| Charakterystyka **RX** | `3CFB0002-6F66-44DE-A34A-0BCE651D326C` | Write | zapis: szyfrowane łącze | Aplikacja → Harfa |
| Charakterystyka **TX** | `3CFB0003-6F66-44DE-A34A-0BCE651D326C` | Notify | zapis CCCD: szyfrowane łącze | Harfa → Aplikacja |

- Każdy zapis do RX oraz każda notyfikacja z TX zawiera **dokładnie jedną ramkę**. Ramki nie są dzielone ani łączone. Maksymalna długość wartości RX wynosi 20 bajtów.
- Aplikacja **MUSI** włączyć notyfikacje (zapis do deskryptora CCCD charakterystyki TX) w każdym połączeniu przed wysłaniem pierwszej komendy. **NIE MOŻE** polegać na tym, że harfa zapamiętała stan CCCD z poprzedniego połączenia.
- Aplikacja **MUSI** zapisywać RX wyłącznie przez Write Request (na Androidzie `WRITE_TYPE_DEFAULT`). Harfa **NIE MOŻE** deklarować właściwości *Write Without Response*. Odpowiedź na Write Request niesie wynik wykonania komendy (sekcja 5.2).
- Bateria, wersja firmware i możliwości instrumentu są przesyłane wiadomościami protokołu. Harfa nie udostępnia standardowych usług Battery Service ani Device Information Service.

### 1.2 Identyfikacja urządzenia (advertising)

Aplikacja **NIE MOŻE** identyfikować harfy po adresie MAC.

- Harfa **MUSI** umieszczać 128-bitowy UUID usługi HARFA w pakiecie reklamowym (*Complete List of 128-bit Service UUIDs*).
- Harfa **MUSI** umieszczać nazwę urządzenia w odpowiedzi na skanowanie (*Scan Response*) w formacie `HARFA-XXXX`, gdzie `XXXX` to młodsze 16 bitów `device_id` zapisane czterema wielkimi cyframi szesnastkowymi (np. `device_id = 0x1234ABCD` → `HARFA-ABCD`).
- Aplikacja **MUSI** wyszukiwać urządzenia filtrem po UUID usługi. Nazwa służy wyłącznie do prezentacji użytkownikowi.
- Po udanym handshake aplikacja **POWINNA** zapamiętać `device_id` (z `DEVICE_INFO`, sekcja 4.2) jako trwały identyfikator instrumentu. Ostatni adres BLE **MOŻE** być przechowywany wyłącznie jako wskazówka przyspieszająca ponowne połączenie.

### 1.3 Parametry połączenia

- Protokół **MUSI** działać przy domyślnym `ATT_MTU = 23`, czyli maksymalnie **20 bajtów** na ramkę. Aplikacja **MOŻE** negocjować większe MTU, ale nie zmienia to limitów protokołu.
- Aplikacja **POWINNA** żądać wysokiego priorytetu połączenia (interwał 7,5–15 ms), aby opóźnienie zdarzenia struny nie przekraczało ~50 ms.

### 1.4 Bezpieczeństwo

Decyzja i rozważane alternatywy: [ADR 015](../adr/015-ble-pairing-and-att-confirmations.md).

- **Parowanie:** LE Secure Connections, metoda **Just Works** (IO capability harfy: `NoInputNoOutput`), z **bondingiem**, klucz szyfrujący 16 B. Harfa **MUSI** odrzucać parowanie LE legacy (tryb Secure Connections Only).
- **Szyfrowanie:** zapis na RX i zapis deskryptora CCCD charakterystyki TX wymagają szyfrowanego łącza. Nie jest wymagana ochrona MITM. Próbę dostępu bez szyfrowania stos harfy odrzuca błędem ATT `0x05` (Insufficient Authentication) lub `0x0F` (Insufficient Encryption), a harfa nie przetwarza ramki.
- Aplikacja **POWINNA** jawnie rozpocząć bonding (na Androidzie `createBond()`) zaraz po połączeniu z niesparowaną harfą, przed wykrywaniem usług, zamiast polegać na automatycznym parowaniu po błędzie `0x05`/`0x0F`. Ze sparowaną harfą łącze jest szyfrowane zapamiętanymi kluczami bez udziału użytkownika.
- Just Works nie chroni przed atakiem MITM w chwili parowania. Użytkownik potwierdza parowanie w systemowym oknie telefonu.
- **Kiedy harfa przyjmuje parowanie:** zawsze, gdy nie ma aktywnego połączenia.
- **Bondy:** harfa **MUSI** przechowywać co najmniej 4 bondy. Listą zarządza stos BLE. Gdy jest pełna, stos usuwa wszystkie bondy przed zapisaniem nowego, a pozostałe telefony trzeba sparować ponownie.
- **Utracony bond:** jeśli jedna strona straciła klucze (np. lista bondów harfy się zapełniła i została wyczyszczona), szyfrowanie zapamiętanymi kluczami się nie powiedzie. Aplikacja **POWINNA** wtedy rozłączyć się i poprosić użytkownika o usunięcie harfy z ustawień Bluetooth telefonu i ponowne sparowanie.

---

## 2. Format ramki

### 2.1 Struktura

```
 bajt:   0        1        2        3        4 ... 4+len-1
       +--------+--------+--------+--------+-----------------+
       |  ver   |  type  |  seq   |  len   |  payload[len]   |
       +--------+--------+--------+--------+-----------------+
```

| Pole | Typ | Opis |
| :--- | :--- | :--- |
| `ver` | u8 | Wersja **główna** (major) protokołu. Dla wersji 3.x: `0x03`. |
| `type` | u8 | Typ wiadomości (sekcja 3). |
| `seq` | u8 | Numer sekwencyjny nadawcy (sekcja 5.1). |
| `len` | u8 | Długość payloadu w bajtach, `0..16`. |
| `payload` | `len` bajtów | Treść zależna od `type`. |

Wersja 3.0 nie ma identyfikatora sesji w ramce (pola `sid` z wersji 2.0). Sesją jest połączenie BLE (sekcja 8.1).

### 2.2 Zasady kodowania

- Wartości wielobajtowe są zapisywane w porządku **little-endian**.
- Pola są **bez znaku** (`u8`, `u16`, `u32`), chyba że opis stanowi inaczej.
- Maksymalna długość ramki: 4 bajty nagłówka + 16 bajtów payloadu = **20 bajtów**.
- Długość ramki **MUSI** wynosić dokładnie `4 + len`. Ramka o innej długości jest niepoprawna (`MALFORMED`).
- Pola zarezerwowane i niezdefiniowane bity **MUSZĄ** być wysyłane jako `0` i **MUSZĄ** być ignorowane przy odbiorze.
- Na diagramach ramki zapisywane są jako ciąg bajtów szesnastkowych, np. `03 20 03 04 05 39 E8 03`.

---

## 3. Katalog wiadomości

### 3.1 Zakresy typów

| Zakres | Kategoria | Kierunek |
| :--- | :--- | :--- |
| `0x00–0x0F` | Sesja i handshake | oba |
| `0x10–0x1F` | System: błędy, bateria | Harfa → Aplikacja |
| `0x20–0x2F` | Zdarzenia instrumentu | Harfa → Aplikacja |
| `0x30–0x3F` | Komendy LED i lekcji | Aplikacja → Harfa |
| `0x40–0xFF` | Zarezerwowane na przyszłe wersje | – |

### 3.2 Zestawienie (wersja 3.0)

Komendy (A → H) są potwierdzane odpowiedzią ATT na Write Request (sekcja 5.2). Zdarzenia (H → A) są wysyłane notyfikacją i nie są potwierdzane.

| `type` | Nazwa | Kierunek | `len` (min.) | Odpowiedź ATT | Ramki wysyłane po odpowiedzi |
| :---: | :--- | :--- | :---: | :--- | :--- |
| `0x01` | `HELLO` | A → H | 2 | Write Response albo błąd ATT | `DEVICE_INFO`, `CONFIG_STATE`, `BATTERY_STATE` |
| `0x02` | `DEVICE_INFO` | H → A | 13 | – | – |
| `0x03` | `STATE_REQUEST` | A → H | 1 | Write Response albo błąd ATT | żądane ramki stanu |
| `0x10` | ~~`ACK`~~ | – | – | **wycofany w 3.0** (sekcja 3.3) | – |
| `0x11` | `ERROR` | H → A | 3 | – | – |
| `0x12` | `BATTERY_STATE` | H → A | 4 | – | – |
| `0x20` | `STRING_EVENT` | H → A | 4 | – | – |
| `0x21` | `CONFIG_STATE` | H → A | 9 | – | – |
| `0x30` | `LED_SET` | A → H | 3 | Write Response albo błąd ATT | – |
| `0x31` | `LESSON_START` | A → H | 2 | Write Response albo błąd ATT | – |
| `0x32` | `LESSON_STEP` | A → H | 4 | Write Response albo błąd ATT | – |
| `0x33` | `LESSON_RESULT` | A → H | 1 | Write Response albo błąd ATT | – |
| `0x34` | `LESSON_END` | A → H | 0 | Write Response albo błąd ATT | – |
| `0x35` | `LESSON_PAUSE` | A → H | 1 | Write Response albo błąd ATT | – |

### 3.3 Wycofane typy

| `type` | Nazwa | Wycofany w | Zastąpiony przez |
| :---: | :--- | :---: | :--- |
| `0x10` | `ACK` | 3.0 | Write Response / błąd ATT na Write Request (sekcja 5.2, [ADR 015](../adr/015-ble-pairing-and-att-confirmations.md)) |

- Kod wycofanego typu jest **zarezerwowany na stałe** i **NIE MOŻE** zostać użyty ponownie, także w przyszłych wersjach major.
- Harfa 3.0 **NIE MOŻE** wysyłać `ACK`. Dekoder 3.0 traktuje `0x10` jak każdy nieznany typ (`UNKNOWN_TYPE`), więc aplikacja ignoruje taką ramkę (sekcja 7).

---

## 4. Definicje wiadomości

Statusy wymienione przy komendach (`OK`, `NOT_READY`, `INVALID_ARGUMENT` …) harfa przekazuje odpowiedzią ATT na Write Request (sekcje 5.2 i 6.3).

### 4.1 `HELLO` (`0x01`, Aplikacja → Harfa)

Rozpoczyna sesję (sekcja 8.1). Aplikacja wysyła ją jako pierwszą ramkę po włączeniu notyfikacji.

| Offset | Pole | Typ | Opis |
| :---: | :--- | :--- | :--- |
| 0 | `proto_major` | u8 | Wersja główna protokołu aplikacji (równa `ver` z nagłówka). |
| 1 | `proto_minor` | u8 | Najwyższa wersja podrzędna obsługiwana przez aplikację. |

Bajt `ver` (offset 0 nagłówka) jest **zamrożony we wszystkich wersjach protokołu**, aby każda strona mogła rozpoznać niezgodność wersji. Pola `type` i `seq` (offsety 1 i 2) są wspólne dla wersji 1.0, 2.0 i 3.0. Od wersji 3.0 zamrożony jest cały nagłówek, a od wersji 2.0 dwa pierwsze bajty payloadu `HELLO`.

Przykład (protokół 3.0, `seq = 0`): `03 01 00 02 03 00`

### 4.2 `DEVICE_INFO` (`0x02`, Harfa → Aplikacja)

Wysyłany po Write Response na poprawny `HELLO`. Identyfikuje firmware oraz możliwości instrumentu.

| Offset | Pole | Typ | Opis |
| :---: | :--- | :--- | :--- |
| 0 | `proto_major` | u8 | Wersja główna protokołu harfy. |
| 1 | `proto_minor` | u8 | **Wynegocjowana** wersja podrzędna = `min(minor aplikacji, minor harfy)`. |
| 2 | `fw_major` | u8 | Wersja firmware (semver). |
| 3 | `fw_minor` | u8 | |
| 4 | `fw_patch` | u8 | |
| 5 | `hw_rev` | u8 | Rewizja sprzętu (płytki). |
| 6 | `string_count` | u8 | Liczba strun (dla obecnej konstrukcji: `15`). |
| 7 | `caps` | u16 | Maska możliwości (tabela poniżej). |
| 9 | `device_id` | u32 | Unikalny identyfikator instrumentu (np. wyprowadzony z UID mikrokontrolera). |

Maska `caps`:

| Bit | Nazwa | Znaczenie |
| :---: | :--- | :--- |
| 0 | `CAP_LEDS` | Harfa posiada diody LED nad strunami (`LED_SET`, `LESSON_STEP`). |
| 1 | `CAP_BATTERY` | Harfa raportuje stan baterii (`BATTERY_STATE`). |
| 2 | `CAP_LESSON` | Harfa obsługuje komendy `LESSON_*`. |
| 3 | `CAP_DISPLAY` | Harfa posiada wyświetlacz. |
| 4–15 | – | Zarezerwowane (`0`). |

Aplikacja **NIE MOŻE** używać funkcji, której bit w `caps` nie jest ustawiony. Komenda dotycząca nieobsługiwanej funkcji jest odrzucana statusem `UNKNOWN_TYPE` (błąd ATT `0x82`).

Przykład (protokół 3.0, firmware 1.0.0, hw 1, 15 strun, wszystkie możliwości, `device_id = 0x1234ABCD`):
`03 02 00 0D 03 00 01 00 00 01 0F 0F 00 CD AB 34 12`

### 4.3 `STATE_REQUEST` (`0x03`, Aplikacja → Harfa)

Prośba o ponowne przesłanie aktualnego stanu, np. po wykryciu luki w numerach sekwencyjnych.

| Offset | Pole | Typ | Opis |
| :---: | :--- | :--- | :--- |
| 0 | `what` | u8 | bit 0: `CONFIG_STATE`, bit 1: `BATTERY_STATE`. Pozostałe bity zarezerwowane. |

Harfa **MUSI** najpierw odpowiedzieć Write Response, a następnie wysłać żądane ramki stanu w kolejności rosnących bitów.

Przykład (oba stany, `seq = 5`): `03 03 05 01 03`

### 4.4 `ACK` (`0x10`) – wycofany

Typ wycofany w wersji 3.0 (sekcja 3.3). W wersji 2.0 harfa potwierdzała nim przetworzenie komendy (`ack_seq`, `status`). W wersji 3.0 tę rolę pełni odpowiedź ATT na Write Request (sekcja 5.2).

### 4.5 `ERROR` (`0x11`, Harfa → Aplikacja)

Zgłoszenie błędu, którego nie da się przekazać odpowiedzią ATT (sekcja 6.4).

| Offset | Pole | Typ | Opis |
| :---: | :--- | :--- | :--- |
| 0 | `code` | u8 | Kod błędu (sekcja 6). |
| 1 | `ref_seq` | u8 | `seq` ramki, której dotyczy błąd, lub `0xFF` gdy nieznany / błąd spontaniczny. |
| 2 | `ref_type` | u8 | `type` ramki, której dotyczy błąd, lub `0xFF`. |

Payload `ERROR` jest, podobnie jak payload `HELLO`, **zamrożony od wersji 2.0**.

Przykład (odrzucony `HELLO` w wersji 2.0): `03 11 00 03 01 00 01`

### 4.6 `BATTERY_STATE` (`0x12`, Harfa → Aplikacja)

Wymaga `CAP_BATTERY`.

| Offset | Pole | Typ | Opis |
| :---: | :--- | :--- | :--- |
| 0 | `percent` | u8 | Poziom naładowania `0..100`, `0xFF` = nieznany. |
| 1 | `millivolts` | u16 | Napięcie ogniwa w mV, `0` = nieznane. |
| 3 | `flags` | u8 | bit 0: `CHARGING`, bit 1: `EXTERNAL_POWER`, bit 2: `LOW` (≤ 15 %). |

Harfa wysyła `BATTERY_STATE`:
- po handshake,
- natychmiast przy zmianie dowolnej flagi,
- przy zmianie `percent`, nie częściej niż raz na 30 s.

Przykład (80 %, 3900 mV, brak flag, `seq = 2`): `03 12 02 04 50 3C 0F 00`

### 4.7 `STRING_EVENT` (`0x20`, Harfa → Aplikacja)

Zdarzenie przerwania wiązki struny (zagrania struny). Zwolnienie wiązki nie jest raportowane.

| Offset | Pole | Typ | Opis |
| :---: | :--- | :--- | :--- |
| 0 | `string_id` | u8 | Indeks struny `0..14` (zgodnie z [mapowaniem strun](../note-mapping.md)). |
| 1 | `midi` | u8 | **Efektywny** numer MIDI w chwili zdarzenia (wzór z note-mapping §4). |
| 2 | `t_ms` | u16 | Znacznik czasu harfy w ms modulo 65 536. |

- `midi` jest wartością autorytatywną – harfa odtwarza dokładnie ten dźwięk. Aplikacja **MOŻE** weryfikować go na podstawie `CONFIG_STATE`, ale **NIE MOŻE** go nadpisywać.
- `t_ms` służy do wyznaczania odstępów pomiędzy kolejnymi zdarzeniami: `Δ = (t2 − t1) mod 65536`. Nie jest to czas bezwzględny.
- Firmware odpowiada za eliminację drgań (debouncing): jedno przerwanie wiązki = jedno zdarzenie `STRING_EVENT`.

Przykład (struna 5, A3 = MIDI 57, `t_ms = 1000`, `seq = 3`): `03 20 03 04 05 39 E8 03`

### 4.8 `CONFIG_STATE` (`0x21`, Harfa → Aplikacja)

Aktualne strojenie instrumentu: stan przełączników i transpozycja oktawowa. Payload jest **jedyną obowiązującą definicją** ramki konfiguracyjnej opisanej w [note-mapping §6](../note-mapping.md).

| Offset | Pole | Typ | Opis |
| :---: | :--- | :--- | :--- |
| 0 | `octave_shift` | u8 | `OctaveShift + 1` → `0..2` (−1, 0, +1). |
| 1..7 | `lever[0..6]` | 7 × u8 | `LeverOffset + 1` → `0..2` dla stopni C, D, E, F, G, A, B. |
| 8 | `base_octave` | u8 | Oktawa najniższej struny (dla C3: `3`). |

Harfa wysyła `CONFIG_STATE`:
- po handshake,
- **natychmiast po każdej zmianie** przełącznika lub transpozycji, zawsze **przed** kolejnym `STRING_EVENT`, którego `midi` uwzględnia tę zmianę.

Przykład (wszystko w pozycji naturalnej, `seq = 1`): `03 21 01 09 01 01 01 01 01 01 01 01 03`

### 4.9 `LED_SET` (`0x30`, Aplikacja → Harfa)

Ustawia **absolutny** stan diod LED nad strunami. Wymaga `CAP_LEDS`.

| Offset | Pole | Typ | Opis |
| :---: | :--- | :--- | :--- |
| 0 | `mask` | u16 | Bit `i` = dioda nad struną `i`. Diody spoza maski są gaszone. |
| 2 | `mode` | u8 | `0x00` = świecenie ciągłe, `0x01` = miganie. |

- `mask = 0x0000` gasi wszystkie diody.
- Ustawienie bitu `≥ string_count` lub nieznany `mode` → `INVALID_ARGUMENT`.
- Komenda jest idempotentna. Ostatnia wykonana komenda `LED_SET` lub `LESSON_STEP` decyduje o stanie diod.

Przykład (dioda nad struną 0, ciągła, `seq = 4`): `03 30 04 03 01 00 00`

### 4.10 Komendy lekcji

Lekcją steruje **aplikacja**: to ona zna utwór, wybiera kolejne nuty i ocenia poprawność na podstawie `STRING_EVENT`. Harfa jedynie podświetla struny i daje lokalny feedback. Wszystkie komendy lekcji wymagają `CAP_LESSON`.

#### `LESSON_START` (`0x31`)

| Offset | Pole | Typ | Opis |
| :---: | :--- | :--- | :--- |
| 0 | `total_steps` | u16 | Liczba kroków lekcji (informacyjnie, np. dla wyświetlacza). |

Rozpoczęcie nowej lekcji w trakcie trwającej zastępuje ją. Przykład (3 kroki, `seq = 1`): `03 31 01 02 03 00`

#### `LESSON_STEP` (`0x32`)

| Offset | Pole | Typ | Opis |
| :---: | :--- | :--- | :--- |
| 0 | `index` | u16 | Numer kroku, `0..total_steps−1`. |
| 2 | `mask` | u16 | Struny do zagrania w tym kroku (podświetlane ciągle). |

Bez aktywnej lekcji → `NOT_READY`. `index ≥ total_steps` lub niepoprawna maska → `INVALID_ARGUMENT`.

Przykład (krok 0, struna 11, `seq = 2`): `03 32 02 04 00 00 00 08`

#### `LESSON_RESULT` (`0x33`)

| Offset | Pole | Typ | Opis |
| :---: | :--- | :--- | :--- |
| 0 | `result` | u8 | `0x00` = `MISS`, `0x01` = `HIT`, `0x02` = `COMPLETE`. |

Harfa **POWINNA** dać wizualny feedback (sposób zależy od implementacji, np. krótkie mignięcie). Po `COMPLETE` harfa gasi diody, ale lekcja trwa do `LESSON_END`. Przykład (`HIT`, `seq = 3`): `03 33 03 01 01`

#### `LESSON_END` (`0x34`)

Brak payloadu. Kończy lekcję (także wstrzymaną) i gasi diody. Bez aktywnej lekcji → `OK` (idempotentnie). Przykład (`seq = 8`): `03 34 08 00`

#### `LESSON_PAUSE` (`0x35`)

Wstrzymuje albo wznawia lekcję **bez jej kończenia**.

| Offset | Pole | Typ | Opis |
| :---: | :--- | :--- | :--- |
| 0 | `paused` | u8 | `0x01` = wstrzymaj, `0x00` = wznów. |

- Bez aktywnej lekcji → `NOT_READY`. `paused > 1` → `INVALID_ARGUMENT`.
- Wstrzymanie zachowuje `total_steps` i bieżący krok, ale gasi diody. Harfa nadal wysyła `STRING_EVENT`.
- `LESSON_STEP` odebrany w trakcie pauzy jest zapamiętywany jako bieżący krok, ale diody zapalają się dopiero po wznowieniu.
- Wznowienie przywraca diody bieżącego kroku.
- `LESSON_START` i `LESSON_END` zdejmują pauzę. Zerwanie połączenia kończy lekcję razem z pauzą (sekcja 8).
- Komenda jest idempotentna: ponowne wstrzymanie wstrzymanej lekcji (lub wznowienie trwającej) → `OK` bez zmiany stanu.

Przykład (wstrzymanie, `seq = 4`): `03 35 04 01 01`. Wznowienie (`seq = 5`): `03 35 05 01 00`

---

## 5. Niezawodność i potwierdzenia

### 5.1 Numery sekwencyjne

- Każda strona prowadzi **własny** licznik `seq` (u8) dla wysyłanych ramek. Po `255` następuje `0`.
- Liczniki obu stron zaczynają od `0` w każdej nowej sesji (po każdym `HELLO`).
- Każda nowa ramka zwiększa licznik o 1.
- Harfa **NIE MOŻE** odrzucać komend z powodu wartości `seq`. Odpowiedź ATT należy do konkretnego Write Request, a protokół 3.0 nie ma retransmisji, więc `seq` komendy służy tylko do diagnostyki i pola `ref_seq` w `ERROR`.
- Jedynym obowiązkowym zastosowaniem `seq` jest wykrywanie luk w zdarzeniach harfy. Notyfikacje nie są potwierdzane przez ATT, a harfa przy przepełnieniu bufora odrzuca najstarsze `STRING_EVENT` (sekcja 5.2). Aplikacja **POWINNA** wykrywać luki w `seq` zdarzeń harfy. Po wykryciu luki **POWINNA** wysłać `STATE_REQUEST`.

### 5.2 Potwierdzenia komend (odpowiedź ATT)

- Aplikacja wysyła każdą komendę jako Write Request na RX. Harfa przetwarza komendę i dopiero wtedy odpowiada:
  - **Write Response** – komenda wykonana (`OK`),
  - **błąd ATT `0x80 + status`** – komenda **nie** została wykonana (sekcja 6.3).
- Odpowiedź **MUSI** generować firmware po przetworzeniu komendy, a nie stos BLE w chwili zapisu. Na STM32WB55: charakterystyka RX z flagą `GATT_NOTIFY_WRITE_REQ_AND_WAIT_FOR_APPL_RESP` i odpowiedź `aci_gatt_write_resp()` na każde zdarzenie `ACI_GATT_WRITE_PERMIT_REQ`, także dla ramki niepoprawnej.
- Harfa **MUSI** odpowiedzieć w ciągu **100 ms** od otrzymania Write Request.
- Aplikacja wysyła **co najwyżej jedną komendę naraz** i czeka na wynik zapisu (na Androidzie `onCharacteristicWrite`) przed wysłaniem kolejnej. ATT i tak dopuszcza tylko jedno niezakończone żądanie.
- Brak wyniku zapisu w ciągu **1 s** → aplikacja uznaje połączenie za zerwane i rozłącza się (sekcja 8, pkt 10). Nie czeka na timeout ATT (30 s).
- **Brak retransmisji.** ATT gwarantuje dostarczenie żądania albo zerwanie połączenia. Aplikacja **NIE MOŻE** ponawiać komendy, która dostała błąd ATT. Wyjątek: po `BUSY` **MOŻE** wysłać ją później jako nową komendę z nowym `seq`.
- Harfa nie pamięta ostatnio przetworzonej komendy (brak deduplikacji z wersji 2.0).
- **Kolejność:** harfa **MUSI** odesłać odpowiedź ATT przed ramkami, które są skutkiem komendy (`DEVICE_INFO`, ramki stanu). Aplikacja **POWINNA** jednak tolerować sytuację, w której biblioteka BLE dostarczy notyfikację przed callbackiem zapisu.
- Zdarzenia harfy (notyfikacje) nie są potwierdzane.
- Harfa **POWINNA** buforować co najmniej 16 ramek wychodzących. Przy przepełnieniu odrzuca najstarsze `STRING_EVENT` (luka w `seq` pozwala to wykryć).

---

## 6. Kody statusu i błędów

### 6.1 Kody

| Kod | Nazwa | Kod ATT | Znaczenie |
| :---: | :--- | :---: | :--- |
| `0x00` | `OK` | Write Response | Komenda wykonana. |
| `0x01` | `UNSUPPORTED_VERSION` | `0x81` | Nieobsługiwana wersja główna (`ver`). |
| `0x02` | `UNKNOWN_TYPE` | `0x82` | Nieznany typ wiadomości lub funkcja nieobsługiwana przez `caps`. |
| `0x03` | `MALFORMED` | `0x83` | Niepoprawna długość ramki lub payload krótszy od minimum. |
| `0x04` | `INVALID_ARGUMENT` | `0x84` | Wartość pola poza zakresem. |
| `0x05` | `NOT_READY` | `0x85` | Brak handshake lub brak aktywnej lekcji. |
| `0x06` | `BUSY` | `0x86` | Harfa chwilowo nie może wykonać komendy. Aplikacja **MOŻE** ponowić ją później z nowym `seq`. |
| `0x07` | `INTERNAL` | `0x87` | Wewnętrzny błąd harfy. |
| `0x08` | ~~`STALE_SESSION`~~ | – | **Wycofany w 3.0** razem z polem `sid`. Kod zarezerwowany na stałe, **NIE MOŻE** zostać użyty ponownie. |

Kody statusu **MUSZĄ** mieścić się w zakresie `0x00–0x1F`, aby dało się je przekazać błędem ATT z zakresu aplikacji `0x80–0x9F`.

### 6.2 Przetwarzanie zapisu na RX

Harfa przetwarza Write Request na RX w następującej kolejności:

0. Stos BLE, zanim ramka trafi do firmware: łącze nieszyfrowane → błąd ATT `0x05` lub `0x0F`, wartość dłuższa niż 20 bajtów → błąd ATT `0x0D` (Invalid Attribute Value Length). Write Command (bez odpowiedzi) jest odrzucany bez odpowiedzi, bo RX nie ma właściwości *Write Without Response*.
1. Ramka krótsza niż 4 bajty → `MALFORMED` (`0x83`).
2. `ver` różne od obsługiwanej wersji głównej → `UNSUPPORTED_VERSION` (`0x81`). Jeśli notyfikacje TX są włączone, harfa **MUSI** dodatkowo wysłać `ERROR(UNSUPPORTED_VERSION, seq, type)`. `seq` i `type` są odczytywane z offsetów 2 i 1, wspólnych dla wszystkich wersji. Nagłówek ramki `ERROR` zawiera `ver` harfy, dzięki czemu aplikacja poznaje jej wersję.
3. `type = HELLO` → przy błędzie formatu `MALFORMED`, w przeciwnym razie Write Response, a po niej `DEVICE_INFO` i ramki stanu.
4. Brak sesji (przed pierwszym poprawnym `HELLO` w tym połączeniu) → `NOT_READY` (`0x85`).
5. Każda inna komenda → Write Response (`OK`) albo błąd ATT z odpowiednim statusem (`MALFORMED`, `UNKNOWN_TYPE`, `NOT_READY`, `INVALID_ARGUMENT`, `BUSY`, `INTERNAL`).

### 6.3 Mapowanie na kody ATT

- Harfa: `OK` → Write Response. Każdy inny status `s` → błąd ATT o kodzie `0x80 + s`.
- Aplikacja: błąd ATT o kodzie `0x81–0x9F` → status `kod − 0x80`. Pozostałe kody (`0x80` oraz spoza zakresu `0x81–0x9F`) nie pochodzą z protokołu, tylko ze stosu BLE:

| Kod ATT | Znaczenie | Reakcja aplikacji |
| :---: | :--- | :--- |
| `0x05`, `0x0F` | Brak szyfrowania lub bondu | Bonding (sekcja 1.4), potem nowy handshake. |
| `0x03` | Write Not Permitted (np. zapis bez odpowiedzi) | Błąd aplikacji: zalogować. |
| `0x0D` | Ramka dłuższa niż 20 bajtów | Błąd aplikacji: zalogować, traktować jak `MALFORMED`. |
| inne | Błąd stosu BLE | Komenda niewykonana: zalogować, rozłączyć. |

**Kolizja z kodami Androida.** Stos BLE Androida zgłasza w callbacku zapisu także własne, lokalne kody z zakresu `0x80–0x8F` (np. `0x85` = `GATT_ERROR`, 133). Aplikacja nie odróżni ich po samym kodzie od statusu harfy. Dlatego:

- Aplikacja **MUSI** traktować każdy błąd zapisu jako „komenda niewykonana”.
- Reakcja na status **MUSI** być bezpieczna także wtedy, gdy kod pochodzi z lokalnego stosu:

| Status | Reakcja aplikacji |
| :--- | :--- |
| `UNSUPPORTED_VERSION` | Odczytać `ver` z ramki `ERROR`, jeśli przyszła (sekcja 7.2). Komunikat o niezgodnej wersji i rozłączenie. |
| `UNKNOWN_TYPE`, `MALFORMED`, `INVALID_ARGUMENT` | Błąd w aplikacji: zalogować, nie ponawiać. |
| `NOT_READY` | Bez sesji: nowy handshake. Bez lekcji: odrzucić komendę lekcji. |
| `BUSY` | **MOŻE** ponowić później jako nową komendę. |
| `INTERNAL` | Zalogować. Po powtórzeniu rozłączyć. |
| kod spoza `0x81–0x9F` | Tabela powyżej. |

### 6.4 Ramka `ERROR`

W wersji 3.0 harfa wysyła `ERROR` tylko wtedy, gdy wyniku nie da się przekazać odpowiedzią ATT:

- jako uzupełnienie błędu `UNSUPPORTED_VERSION` (sekcja 6.2, pkt 2), aby aplikacja poznała `ver` harfy,
- jako spontaniczny `ERROR(INTERNAL, 0xFF, 0xFF)` przy awarii sprzętowej (np. czujnika).

Aplikacja nie odpowiada na niepoprawne ramki harfy. **MUSI** je odrzucić i **POWINNA** je zalogować.

---

## 7. Wersjonowanie i kompatybilność wsteczna

- Wersja protokołu ma postać `major.minor`. `major` przesyłany jest w każdej ramce (`ver`), `minor` negocjowany w `HELLO` / `DEVICE_INFO`.
- **Zmiana minor** (zgodna wstecz) **MOŻE** wyłącznie:
  - dodawać nowe typy wiadomości z wolnych kodów,
  - dopisywać nowe pola **na końcu** istniejących payloadów,
  - nadawać znaczenie bitom zarezerwowanym (domyślnie `0` = zachowanie dotychczasowe),
  - dodawać nowe kody statusu z zakresu `0x00–0x1F`.
- **Zmiana minor NIE MOŻE**: zmieniać znaczenia, typu, kolejności ani usuwać istniejących pól, ponownie używać kodów `type` (także wycofanych, sekcja 3.3), zmieniać limitu 20 bajtów, sposobu potwierdzania komend ani wymagań bezpieczeństwa z sekcji 1.
- Każda inna zmiana wymaga **zmiany major**. Strony nie muszą obsługiwać więcej niż jednej wersji major.
- Odbiorca **MUSI**:
  - ignorować nadmiarowe bajty na końcu payloadu (`len` większe od znanego minimum),
  - traktować payload krótszy od minimum jako `MALFORMED`,
  - ignorować nieznane zdarzenia (aplikacja) i odpowiadać `UNKNOWN_TYPE` na nieznane komendy (harfa),
  - korzystać z nowych pól i wiadomości dopiero przy wynegocjowanym `minor`, który je definiuje.
- Funkcje opcjonalne sygnalizowane są bitami `caps`, a nie numerem wersji.

### 7.1 Historia wersji

| Wersja | Zmiany |
| :---: | :--- |
| 1.0 | Pierwsza wersja (nigdy nie wydana użytkownikom). |
| 2.0 | Pole `sid` w nagłówku (nagłówek 5 B, payload maks. 15 B), status `STALE_SESSION`, komenda `LESSON_PAUSE` ([ADR 010](../adr/010-ble-session-id-and-pause.md)). Zmiana niezgodna z 1.0. |
| 3.0 | Parowanie LE Secure Connections Just Works z bondingiem, szyfrowanie RX/TX/CCCD, RX tylko przez Write Request, potwierdzenia przez odpowiedź ATT (`0x80 + status`), wycofanie `ACK` (`0x10`), retransmisji i deduplikacji. Usunięcie pola `sid` (nagłówek 4 B, payload maks. 16 B) i statusu `STALE_SESSION`, sesja = połączenie BLE ([ADR 015](../adr/015-ble-pairing-and-att-confirmations.md)). Zmiana niezgodna z 2.0. |

### 7.2 Spotkanie wersji 2.0 i 3.0

- **Aplikacja 3.0, harfa 2.0.** RX harfy 2.0 przyjmuje Write Request, a stos potwierdza zapis automatycznie. Harfa odsyła `ERROR(UNSUPPORTED_VERSION)` w formacie 2.0, np. `02 11 00 00 03 01 00 01`. Aplikacja **MUSI** sprawdzić bajt `ver` każdej odebranej ramki przed dekodowaniem i przy `ver ≠ 0x03` uznać, że harfa używa innej wersji protokołu.
- **Aplikacja 2.0, harfa 3.0.** Aplikacja 2.0 wysyła `HELLO` jako Write Command, który harfa 3.0 odrzuca bez odpowiedzi. Aplikacja 2.0 kończy handshake timeoutem i rozłącza się. Jest to akceptowalne, bo firmware 2.0 działa tylko w mocku ESP32 ([ADR 015](../adr/015-ble-pairing-and-att-confirmations.md)).

---

## 8. Cykl życia sesji

**Sesja** to okres od poprawnego `HELLO` do zerwania połączenia BLE. Jedno połączenie to co najwyżej jedna sesja: nowa sesja wymaga rozłączenia i ponownego połączenia. Wymaganie [ADR 001](../adr/001-system-responsibilities.md), aby komendy lekcji z poprzedniej sesji nie zmieniały stanu LED po ponownym połączeniu, spełniają razem: granica połączenia BLE, obowiązkowy `HELLO` w każdym połączeniu, zakończenie lekcji po zerwaniu połączenia i lokalna generacja sesji w aplikacji (sekcja 8.1).

### 8.1 Sesja i komendy z poprzedniej sesji

- Ramki nie niosą identyfikatora sesji. Ramka z poprzedniego połączenia nie może zostać dostarczona w nowym, a zdarzenia harfy należą zawsze do bieżącego połączenia.
- Aplikacja **NIE MOŻE** wysłać `HELLO` po otrzymaniu `DEVICE_INFO` w tym samym połączeniu. Ponowienia `HELLO` w trakcie handshake (sekcja 8.2, pkt 4) są dozwolone. Harfa traktuje każdy poprawny `HELLO` jak początek sesji (zerowanie liczników, zakończenie lekcji, zgaszenie diod).
- Aplikacja **MUSI** przypisać każdej komendzie lokalną generację sesji (licznik połączeń) w chwili jej utworzenia i **MUSI** odrzucić komendę, której generacja różni się od bieżącej. Sprawdzenie **MUSI** odbywać się w tej samej sekcji krytycznej, w której komenda jest kodowana i zapisywana na RX.
- Harfa nie rozpoznaje komend z poprzedniej sesji. Komenda, która mimo to dotrze po ponownym połączeniu, jest obsługiwana według bieżącego stanu: przed `HELLO` dostaje `NOT_READY`, a komenda lekcji bez aktywnej lekcji też `NOT_READY` (sekcja 9.9).

### 8.2 Przebieg

1. Aplikacja skanuje z filtrem po UUID usługi HARFA i łączy się z wybraną harfą.
2. Niesparowana harfa: aplikacja rozpoczyna bonding (LE Secure Connections, Just Works). Sparowana harfa: łącze jest szyfrowane zapamiętanymi kluczami. Nieudane parowanie lub szyfrowanie → rozłączenie i komunikat dla użytkownika (sekcja 1.4).
3. Aplikacja (opcjonalnie) negocjuje MTU, wykrywa usługi i włącza notyfikacje TX.
4. Aplikacja wysyła `HELLO` jako Write Request. Błąd ATT → reakcja według sekcji 6.3. Write Response bez `DEVICE_INFO` w ciągu **1 s** → ponowienie `HELLO`, maksymalnie 3 razy, potem rozłączenie.
5. Harfa odpowiada Write Response, wysyła `DEVICE_INFO`, a następnie `CONFIG_STATE` i (przy `CAP_BATTERY`) `BATTERY_STATE`.
6. Sesja jest aktywna: harfa wysyła zdarzenia, aplikacja komendy.
7. Przed `HELLO` harfa **NIE MOŻE** wysyłać zdarzeń, a każdą komendę inną niż `HELLO` odrzuca statusem `NOT_READY` (błąd ATT `0x85`).
8. Aplikacja, która chce rozpocząć nową sesję, rozłącza się i wraca do pkt 1 (sekcja 8.1).
9. Po zerwaniu połączenia harfa **MUSI** zakończyć lekcję i zgasić diody. Bond zostaje. Po ponownym połączeniu obowiązuje pełny handshake.
10. Po zerwaniu połączenia aplikacja **MUSI** porzucić komendę czekającą na odpowiedź ATT i wszystkie zakolejkowane komendy i **NIE MOŻE** wysłać ich w nowej sesji. Kontynuacja lekcji wymaga wysłania w nowej sesji `LESSON_START` oraz ostatniego nieukończonego `LESSON_STEP` z nowymi numerami `seq`. Wstrzymanie lekcji (`LESSON_PAUSE`) nie przetrwa zerwania połączenia.

---

## 9. Przykładowe sekwencje

Notacja: `A` – aplikacja, `H` – harfa. Przy każdej ramce podano jej pełny zapis szesnastkowy. „Write Request” to zapis komendy na RX, „Write Response” i „błąd ATT” to odpowiedź harfy na ten zapis. Pozostałe strzałki od harfy to notyfikacje TX.

### 9.1 Pierwsze połączenie: parowanie i handshake

```mermaid
sequenceDiagram
    participant A as Aplikacja
    participant H as Harfa
    A->>H: skan (filtr UUID), połączenie
    A->>H: parowanie LE Secure Connections, Just Works, bonding
    Note over A: systemowe okno „Sparować z HARFA-ABCD?”
    H-->>A: łącze szyfrowane, klucze zapisane po obu stronach
    A->>H: włączenie CCCD na TX (zapis szyfrowany)
    A->>H: Write Request: HELLO v3.0 — 03 01 00 02 03 00
    H-->>A: Write Response
    H-->>A: DEVICE_INFO — 03 02 00 0D 03 00 01 00 00 01 0F 0F 00 CD AB 34 12
    H-->>A: CONFIG_STATE (wszystko naturalne) — 03 21 01 09 01 01 01 01 01 01 01 01 03
    H-->>A: BATTERY_STATE 80 %, 3900 mV — 03 12 02 04 50 3C 0F 00
```

### 9.2 Niezgodna wersja główna

Aplikacja w wersji 3.0 łączy się z harfą obsługującą wyłącznie wersję 2 (mock ESP32). Harfa odpowiada ramką `ERROR` w swoim formacie. Aplikacja rozpoznaje niezgodność po bajcie `ver`.

```mermaid
sequenceDiagram
    participant A as Aplikacja (v3)
    participant H as Harfa (v2)
    A->>H: Write Request: HELLO v3.0 — 03 01 00 02 03 00
    H-->>A: Write Response (automatyczna, stos harfy 2.0)
    H-->>A: ERROR UNSUPPORTED_VERSION (ver=2) — 02 11 00 00 03 01 00 01
    Note over A: komunikat „Zaktualizuj firmware harfy” i rozłączenie
```

Odwrotnie, harfa 3.0 odpowiada na ramkę z innym `ver` błędem ATT `0x81` i ramką `03 11 00 03 01 00 01` (sekcja 6.2, pkt 2).

### 9.3 Gra swobodna i zmiana przełącznika

```mermaid
sequenceDiagram
    participant A as Aplikacja
    participant H as Harfa
    H-->>A: STRING_EVENT struna 5, A3 (57), t=1000 — 03 20 03 04 05 39 E8 03
    Note over H: przełącznik A → krzyżyk (+1)
    H-->>A: CONFIG_STATE lever[A]=+1 — 03 21 04 09 01 01 01 01 01 01 02 01 03
    H-->>A: STRING_EVENT struna 5, A#3 (58), t=1250 — 03 20 05 04 05 3A E2 04
```

### 9.4 Lekcja

Lekcja z 3 krokami, pierwszy krok to struna 11 (G4, MIDI 67).

```mermaid
sequenceDiagram
    participant A as Aplikacja
    participant H as Harfa
    A->>H: Write Request: LESSON_START 3 kroki — 03 31 01 02 03 00
    H-->>A: Write Response
    A->>H: Write Request: LESSON_STEP 0, struna 11 — 03 32 02 04 00 00 00 08
    H-->>A: Write Response
    Note over H: dioda nad struną 11 świeci
    H-->>A: STRING_EVENT struna 11, G4 (67), t=5000 — 03 20 06 04 0B 43 88 13
    Note over A: oczekiwano 67, zagrano 67 → trafienie
    A->>H: Write Request: LESSON_RESULT HIT — 03 33 03 01 01
    H-->>A: Write Response
    Note over A,H: kroki 1 i 2 analogicznie (seq aplikacji 4–7)
    A->>H: Write Request: LESSON_END — 03 34 08 00
    H-->>A: Write Response
```

### 9.5 Brak odpowiedzi na zapis

```mermaid
sequenceDiagram
    participant A as Aplikacja
    participant H as Harfa
    A->>H: Write Request: LED_SET struna 0 — 03 30 04 03 01 00 00
    Note over H: brak odpowiedzi (np. zawieszony firmware)
    Note over A: brak wyniku zapisu po 1 s → połączenie zerwane
    A->>H: rozłączenie (bez retransmisji)
    Note over A: ponowne połączenie i pełny handshake (sekcja 8.2)
```

### 9.6 Błędny argument

```mermaid
sequenceDiagram
    participant A as Aplikacja
    participant H as Harfa
    A->>H: Write Request: LED_SET maska 0x8000 (struna 15) — 03 30 05 03 00 80 00
    H-->>A: błąd ATT 0x84 (INVALID_ARGUMENT)
    Note over A: komenda niewykonana, bez ponawiania
```

### 9.7 Niski poziom baterii

```mermaid
sequenceDiagram
    participant A as Aplikacja
    participant H as Harfa
    Note over H: poziom spada do 15 %
    H-->>A: BATTERY_STATE 15 %, 3450 mV, LOW — 03 12 0D 04 0F 7A 0D 04
    Note over A: ostrzeżenie o niskim poziomie baterii
    Note over H: podłączenie zasilacza USB-C
    H-->>A: BATTERY_STATE 15 %, CHARGING + EXTERNAL_POWER + LOW — 03 12 0E 04 0F 7A 0D 07
```

### 9.8 Wstrzymanie i wznowienie lekcji

Lekcja trwa, bieżący krok to struna 11. Użytkownik wstrzymuje lekcję, a potem ją wznawia w tej samej sesji.

```mermaid
sequenceDiagram
    participant A as Aplikacja
    participant H as Harfa
    A->>H: Write Request: LESSON_PAUSE wstrzymaj — 03 35 04 01 01
    H-->>A: Write Response
    Note over H: diody zgaszone, lekcja i krok zachowane
    A->>H: Write Request: LESSON_PAUSE wznów — 03 35 05 01 00
    H-->>A: Write Response
    Note over H: dioda nad struną 11 świeci ponownie
```

### 9.9 Ponowne połączenie i komenda z poprzedniej sesji

Po zerwaniu połączenia aplikacja łączy się ponownie ze sparowaną harfą i nawiązuje nową sesję. Z powodu błędu w aplikacji (generacja sesji nie została sprawdzona, sekcja 8.1) do harfy trafia `LESSON_STEP` przygotowany w poprzedniej sesji, zanim aplikacja wysłała nowy `LESSON_START`.

```mermaid
sequenceDiagram
    participant A as Aplikacja
    participant H as Harfa
    A->>H: połączenie, szyfrowanie zapamiętanymi kluczami (bez okna parowania)
    Note over H: lekcja zakończona przy zerwaniu połączenia
    A->>H: Write Request: HELLO v3.0 — 03 01 00 02 03 00
    H-->>A: Write Response
    H-->>A: DEVICE_INFO — 03 02 00 0D 03 00 01 00 00 01 0F 0F 00 CD AB 34 12
    A->>H: Write Request: LESSON_STEP z poprzedniej sesji — 03 32 01 04 00 00 00 08
    H-->>A: błąd ATT 0x85 (NOT_READY)
    Note over H: brak aktywnej lekcji, diody bez zmian
```

---

## 10. Wektory testowe i testy kontraktowe

Integralną, normatywną częścią specyfikacji 3.0 jest plik `docs/protocol/test-vectors-v3.json`. Zawiera on listę ramek w zapisie szesnastkowym wraz z oczekiwanym wynikiem dekodowania oraz tabelę mapowania statusów na kody ATT. Obie implementacje (aplikacja i firmware) **MUSZĄ** przechodzić testy oparte na tym samym pliku:

- dla wektorów poprawnych: `decode(hex) == decoded` oraz `encode(decoded) == hex`,
- dla wektorów niepoprawnych: dekodowanie zwraca wskazany kod błędu,
- dla mapowania ATT: `status → kod ATT` i `kod ATT → status` zgodnie z sekcją 6.3.

Opis pól pliku znajduje się w jego sekcji `format`.

Kodeki 3.0 znajdują się w `firmware/protocol/v3/` (C) i w pakiecie `com.example.harpapp.protocol.v3` (Kotlin).

### 10.1 Kolejność walidacji przy dekodowaniu

Aby obie implementacje zwracały ten sam błąd dla tej samej ramki, dekoder **MUSI** sprawdzać warunki w poniższej kolejności i zwrócić pierwszy napotkany błąd:

1. Długość ramki < 4 → `MALFORMED`.
2. `ver` ≠ obsługiwana wersja główna → `UNSUPPORTED_VERSION`.
3. `len > 16` lub długość ramki ≠ `4 + len` → `MALFORMED`.
4. Nieznany `type` (także wycofany `0x10`) → `UNKNOWN_TYPE`.
5. `len` mniejsze od minimum dla danego typu (sekcja 3.2) → `MALFORMED`.
6. Wartość pola poza zakresem → `INVALID_ARGUMENT`:
   - `string_id > 14`,
   - ustawiony bit 15 w `mask` (`LED_SET`, `LESSON_STEP`),
   - `mode > 1`, `result > 2`, `paused > 1`,
   - `percent` w zakresie `101..254`,
   - zakodowane `octave_shift` lub `lever` > 2.

Zarezerwowane bity (`caps`, `flags`, `what`) dekoder zeruje. Nadmiarowe bajty na końcu payloadu pomija. Walidacja zależna od stanu sesji (np. `index ≥ total_steps`, `NOT_READY`) nie należy do dekodera.

Plik **MUSI** zawierać co najmniej:
- jeden poprawny wektor dla każdej wiadomości z sekcji 3.2 (poza wycofanymi),
- wartości graniczne: struny `0` i `14`, `seq = 255`, pełna maska `0x7FFF`, payload o długości 16 bajtów,
- przypadki niepoprawne: ramka krótsza niż 4 bajty, `len` niezgodne z długością ramki, payload krótszy od minimum, struna `15`, nieobsługiwane `ver` (w tym ramka 2.0),
- przypadki kompatybilności: nadmiarowe bajty na końcu payloadu (ramka dekoduje się poprawnie), nieznany `type` (`UNKNOWN_TYPE`), wycofany `ACK` (`UNKNOWN_TYPE`),
- mapowanie ATT dla każdego kodu z sekcji 6.1 (także wycofanego `0x08`), największego kodu statusu `0x1F` oraz kodów ATT spoza protokołu (`0x80`, `0x05`, `0x0F`, `0x0D`, kod powyżej `0x9F`).

Przykładowe sekwencje z sekcji 9 **POWINNY** mieć odpowiadające im wektory.

### 10.2 Wersja 2.0

Do czasu przejścia aplikacji i mocka ESP32 na wersję 3.0 w repozytorium zostają: wektory 2.0 (`docs/protocol/test-vectors.json`), kodek C 2.0 (`firmware/protocol/`) i kodek Kotlin 2.0 (`com.example.harpapp.protocol`) wraz z ich testami. Opisuje je wersja 2.0 tego dokumentu (historia repozytorium, stan sprzed [ADR 015](../adr/015-ble-pairing-and-att-confirmations.md)).
