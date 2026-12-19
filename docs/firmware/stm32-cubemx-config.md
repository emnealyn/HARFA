# Konfiguracja projektu STM32 (CubeMX)

Dokument opisuje konfigurację projektu `firmware/harfa_fw` przygotowaną w STM32CubeMX w ramach zadania HARFA-56: co jest włączone, z jakimi wartościami i dlaczego.

Źródłem prawdy jest plik `firmware/harfa_fw/harfa_fw.ioc`. Wszystkie zmiany konfiguracji należy wprowadzać w CubeMX i ponownie generować kod. Zmiany w wygenerowanych plikach są dozwolone wyłącznie między znacznikami `USER CODE BEGIN` / `USER CODE END`, w przeciwnym razie zostaną nadpisane.

## 1. Środowisko

| Element | Wartość |
|---|---|
| Płytka | P-NUCLEO-WB55 (Nucleo-WB55, MB1355) |
| Mikrokontroler | STM32WB55RGV6 (VFQFPN68, 1 MB Flash) |
| STM32CubeMX | 6.19.0 |
| Pakiet firmware | STM32Cube FW_WB V1.25.0 |
| Toolchain | CMake + Ninja, GCC `gnu-tools-for-stm32` 15.3.1 (bundle STM32Cube) |
| Edytor | VS Code z rozszerzeniem STM32Cube for Visual Studio Code |
| Programator | STM32CubeProgrammer CLI 2.24.0 (bundle STM32Cube) |

**Dlaczego VS Code, a nie STM32CubeIDE:** reszta projektu (aplikacja, dokumentacja) jest rozwijana poza Eclipse, a projekt CMake buduje się tak samo w VS Code, z terminala i w CI. CubeMX pozostaje narzędziem do konfiguracji sprzętu.

## 2. Architektura mikrokontrolera

STM32WB55 ma dwa rdzenie:

| Rdzeń | Rola | Oprogramowanie |
|---|---|---|
| CPU1, Cortex-M4, 64 MHz | aplikacja harfy | nasz firmware (`harfa_fw.elf`) |
| CPU2, Cortex-M0+, 32 MHz | radio i stos BLE | binarka ST wgrywana przez FUS |

Rdzenie komunikują się przez współdzieloną pamięć SRAM2 i peryferium **IPCC** (skrzynka pocztowa z przerwaniami). Dostęp do wspólnych zasobów (zegary, Flash, generator liczb losowych) synchronizuje **HSEM** (sprzętowe semafory).

Stan oprogramowania CPU2 na płytce deweloperskiej (odczyt z tablicy informacyjnej pod `0x20030028`):

| Składnik | Wersja |
|---|---|
| FUS | 2.2.0 |
| Stos bezprzewodowy | 1.25.0, typ: pełny stos BLE (`stm32wb5x_BLE_Stack_full_fw.bin`) |

**Firmware wymaga stosu 1.25.0 na CPU2.** Wersja stosu musi odpowiadać pakietowi FW_WB, z którego wygenerowano kod. Płytka deweloperska miała fabrycznie FUS 1.2.0 i stos 1.13.2; zaktualizowano ją w HARFA-55 (procedura w sekcji 12). Ze stosem 1.13.2 odpowiedź na zapis do RX nie dociera do telefonu: zapis kończy się po kilku sekundach błędem 133, a potem połączenie się zrywa.

## 3. Zegary (Clock Configuration)

| Sygnał | Źródło | Częstotliwość |
|---|---|---|
| HSE | kwarc 32 MHz na płytce | 32 MHz |
| LSE | kwarc 32,768 kHz na płytce, siła sterowania `MEDIUMHIGH` | 32,768 kHz |
| PLL | HSE / M=2 × N=8 / R=2 | 64 MHz |
| SYSCLK, HCLK1 (CPU1), APB1, APB2 | PLL | 64 MHz |
| HCLK2 (CPU2) | SYSCLK / 2 | 32 MHz |
| HCLK4 (AHB4, Flash, SRAM2) | SYSCLK / 1 | 64 MHz |
| APB3 / HCLK RF | stałe | 16 MHz |
| RTC | LSE | 32,768 kHz |
| RF wakeup (budzenie radia) | LSE | 32,768 kHz |
| SMPS | HSI | 16 MHz |
| Opóźnienie Flash | `FLASH_LATENCY_3` | |

Uzasadnienie:

- **HSE 32 MHz jest wymagany przez radio.** Częstotliwość nośna BLE jest wytwarzana z HSE, więc radio nie działa na wewnętrznym oscylatorze HSI. Domyślnie w CubeMX HSE był wyłączony (`Disable`) i trzeba go było przełączyć na `Crystal/Ceramic Resonator`.
- **LSE zamiast LSI.** Stos BLE odmierza nim czas między zdarzeniami połączenia i budzi radio. LSE (kwarc) ma dokładność rzędu ±20 ppm, LSI (RC) rzędu kilku procent. Przy niedokładnym zegarze stos musi dłużej nasłuchiwać przed każdym zdarzeniem, co pogarsza stabilność połączenia i zwiększa pobór prądu. W `app_conf.h` źródłem zegara niskiej częstotliwości dla CPU2 jest LSE (`CFG_BLE_LS_SOURCE ... SHCI_C2_BLE_INIT_CFG_BLE_LS_CLK_LSE`).
- **64 MHz z PLL.** Maksymalne taktowanie CPU1 daje zapas mocy na przyszłą syntezę dźwięku i obsługę czujników. Przy 64 MHz wymagane są 3 cykle opóźnienia Flash.
- **CPU2 na 32 MHz.** Zgodnie z wymaganiem ST dla stosu BLE (HCLK2 ≤ 32 MHz).
- Bez tych zmian projekt by się wygenerował, ale radio nie wystartowałoby (brak HSE), a CubeMX zgłaszał błąd konfiguracji STM32_WPAN.

## 4. Peryferia systemowe

| Peryferium | Ustawienie | Po co |
|---|---|---|
| HSEM | Activated | synchronizacja dostępu do zasobów współdzielonych przez CPU1 i CPU2, wymagane przez STM32_WPAN |
| IPCC | Activated | wymiana komunikatów z CPU2 (komendy HCI/ACI i zdarzenia BLE) |
| RTC | Activated, Wake Up Internal, zegar LSE | podstawa **Timer Servera** (`hw_timerserver.c`), czyli programowych timerów używanych przez stos BLE i aplikację; budzik wake-up taktowany `RTCCLK/16` |
| RF1 | Activated | wyprowadzenie antenowe radia |
| SYS | Timebase: SysTick | podstawa czasu HAL (`HAL_Delay`, `HAL_GetTick`) |
| Sequencer | Enabled | prosty planista zadań ST (`UTIL_SEQ`), przez który stos BLE zleca przetwarzanie zdarzeń w pętli głównej (`MX_APPE_Process`) |
| Tiny LPM | Enabled | menedżer trybów niskiego poboru wymagany przez STM32_WPAN; same tryby uśpienia są wyłączone (`CFG_LPM_SUPPORTED 0`) |
| BSP P-NUCLEO-WB55 | LED1–LED3, przyciski SW1–SW3; VCP wyłączony | diody i przyciski do diagnostyki; port szeregowy przez ST-LINK (VCP) na razie niepotrzebny |
| Debug | SWD (PA13, PA14), SWO (PB3) | wgrywanie i debugowanie przez ST-LINK; `CFG_DEBUGGER_SUPPORTED 1` utrzymuje debugger aktywny |

## 5. Przerwania (NVIC)

| Przerwanie | Włączone | Po co |
|---|---|---|
| `IPCC_C1_RX_IRQn` (IPCC RX occupied) | tak | odbiór komunikatów od CPU2 |
| `IPCC_C1_TX_IRQn` (IPCC TX free) | tak | informacja, że CPU2 odebrał komunikat i kanał jest wolny |
| `RTC_WKUP_IRQn` (RTC wake-up przez EXTI 19) | tak | tyknięcia Timer Servera |
| `HSEM_IRQn` | tak | zwolnienie semafora przez CPU2 |
| `EXTI0`, `EXTI1`, `EXTI4` | tak | przyciski SW1–SW3 z BSP |
| `SysTick_IRQn` | tak | podstawa czasu HAL |

Priorytety pozostały domyślne (grupa `NVIC_PRIORITYGROUP_4`).

**Ważne:** CubeMX nie zgłasza błędu, jeśli przerwania IPCC i RTC wake-up są wyłączone, mimo że STM32_WPAN ich wymaga. W pierwszej wersji projektu były wyłączone. Pierwszy komunikat od CPU2 wywoływał wtedy przerwanie bez procedury obsługi, procesor trafiał do `Default_Handler` (pętla nieskończona) i program stawał tuż po starcie. Objaw: świecące na stałe LED2 i LED3. Po włączeniu przerwań CubeMX generuje w `stm32wbxx_it.c` funkcje `IPCC_C1_RX_IRQHandler`, `IPCC_C1_TX_IRQHandler` i `RTC_WKUP_IRQHandler`.

## 6. STM32_WPAN: BLE

### 6.1 Rola i rozgłaszanie

| Parametr | Wartość | Uzasadnienie |
|---|---|---|
| Szablon aplikacji | Custom Template (P2P Server wyłączony) | własna usługa zamiast demonstracyjnej usługi ST |
| Rola GAP | Peripheral | harfa jest urządzeniem, do którego łączy się telefon (centralny) |
| Liczba połączeń (`CFG_BLE_NUM_LINK`) | 1 | protokół przewiduje jedną aplikację połączoną z harfą naraz |
| Nazwa GAP (`CFG_GAP_DEVICE_NAME`) | `HARFA` | wartość charakterystyki Device Name w usłudze Generic Access; nazwa widoczna w skanowaniu jest ustawiana osobno (sekcja 8) |
| Dane rozgłoszeniowe | pełna lista 128-bitowych UUID usług: UUID usługi HARFA | aplikacja wyszukuje harfę filtrem po UUID usługi (`docs/protocol/ble-protocol.md`, sekcja wykrywania) |
| Typ rozgłaszania | `ADV_IND`, interwał 80–100 ms | rozgłaszanie z możliwością połączenia i skanowania; szybkie wykrywanie |
| Adres | publiczny, wyprowadzany z UID chipa (`BleGetBdAddress`) | unikalny dla każdej płytki bez ręcznej konfiguracji; dla płytki deweloperskiej `00:80:E1:27:56:9C` |
| Prywatność | wyłączona (`PRIVACY_DISABLED`) | identyfikacja harfy opiera się na UUID usługi i `device_id`, a nie na ukrywaniu adresu |

CubeMX przyjmuje UUID w kolejności czytelnej dla człowieka i sam odwraca go do kolejności bajtów BLE (little-endian) w `a_AdvData` w `app_ble.c`.

### 6.2 Usługa HARFA (GATT)

| Element | Short / long name | UUID | Właściwości | Uprawnienia | Zdarzenia do aplikacji | Długość |
|---|---|---|---|---|---|---|
| Usługa | `HRF` / `HARFA` | `3CFB0001-6F66-44DE-A34A-0BCE651D326C` | | | | |
| Charakterystyka RX | `RX` / `RX` | `3CFB0002-6F66-44DE-A34A-0BCE651D326C` | Write (z odpowiedzią) | zapis tylko szyfrowany | `GATT_NOTIFY_WRITE_REQ_AND_WAIT_FOR_APPL_RESP` | do 20 B, zmienna |
| Charakterystyka TX | `TX` / `TX` | `3CFB0003-6F66-44DE-A34A-0BCE651D326C` | Notify | zapis CCCD tylko szyfrowany | `GATT_NOTIFY_ATTRIBUTE_WRITE` | do 20 B, zmienna |

Uzasadnienie (protokół BLE 3.0, ADR 015):

- **Pełne 128-bitowe UUID.** Krótkie 16-bitowe UUID są zarezerwowane dla usług standardowych Bluetooth SIG. Własna usługa musi mieć UUID 128-bitowy.
- **Nazwy RX/TX z perspektywy harfy.** RX to kanał odbioru (telefon → harfa), TX nadawania (harfa → telefon), zgodnie z nazewnictwem w specyfikacji protokołu. Nazwy z CubeMX trafiają tylko do kodu (np. `COPY_RX_UUID`); przez radio przesyłany jest wyłącznie UUID, dlatego nRF Connect pokazuje usługę jako *Unknown Service*.
- **RX jako Write z odpowiedzią, nie Write Without Response.** W protokole 3.0 każdy zapis dostaje odpowiedź ATT, a błąd protokołu jest zgłaszany kodem ATT `0x80 + status`. Zastąpiło to ramki `ACK` z protokołu 2.0.
- **`WAIT_FOR_APPL_RESP` dla RX.** Stos nie odpowiada na zapis sam, tylko przekazuje go aplikacji (zdarzenie `ACI_GATT_WRITE_PERMIT_REQ`). Dzięki temu firmware może zdekodować ramkę i odesłać sukces albo konkretny kod błędu (`aci_gatt_write_resp`).
- **Uprawnienie `ENCRY_WRITE`.** Zapis do RX i włączenie powiadomień na TX wymagają szyfrowanego łącza. Pierwsza taka próba bez szyfrowania powoduje, że telefon automatycznie rozpoczyna parowanie.
- **20 B.** Maksymalny rozmiar ramki protokołu: 4 B nagłówka + do 16 B danych. Mieści się w domyślnym MTU BLE (23 B, z czego 20 B na wartość), więc nie wymaga negocjacji MTU.

### 6.3 Bezpieczeństwo i parowanie

| Parametr (`app_conf.h`) | Wartość | Gdzie w CubeMX |
|---|---|---|
| `PAIRING_PARAMETERS` | ON | Configuration → BLE Pairing |
| `CFG_BONDING_MODE` | 1 (bonding włączony) | BLE Pairing |
| `CFG_SC_SUPPORT` | `CFG_SECURE_MANDATORY` (tylko LE Secure Connections) | BLE Pairing |
| `CFG_ENCRYPTION_KEY_SIZE_MIN` | 16 | BLE Pairing |
| `CFG_IO_CAPABILITY` | `CFG_IO_CAPABILITY_NO_INPUT_NO_OUTPUT` | Configuration → Application parameters |
| `CFG_MITM_PROTECTION` | `CFG_MITM_PROTECTION_NOT_REQUIRED` | Application parameters |

Uzasadnienie (ADR 015):

- **LE Secure Connections Only.** Klucze uzgadniane metodą ECDH. Starsze parowanie (Legacy) jest podatne na podsłuch i zostało wykluczone.
- **Just Works.** Harfa nie ma wyświetlacza ani klawiatury (`NoInputNoOutput`), więc nie da się porównać ani wpisać kodu PIN. Konsekwencją jest brak ochrony przed atakiem man-in-the-middle w chwili parowania (`MITM_NOT_REQUIRED`), co jest akceptowalne dla instrumentu muzycznego.
- **Bonding.** Klucze są zapamiętywane po obu stronach (po stronie harfy w pamięci Flash CPU2), więc kolejne połączenia są szyfrowane bez ponownego pytania o parowanie, także po resecie płytki.
- **Klucz 16 B.** Najsilniejszy dopuszczalny w BLE; nie ma powodu akceptować krótszych.

## 7. Pozostałe parametry BLE (wartości domyślne CubeMX)

Niezmieniane, zapisane dla porządku:

| Parametr | Wartość |
|---|---|
| `CFG_TX_POWER` | `0x18` (około 0 dBm) |
| `CFG_BLE_MAX_ATT_MTU` | 156 |
| `CFG_BLE_NUM_GATT_SERVICES` / `ATTRIBUTES` | 8 / 68 |
| `CFG_BLE_DATA_LENGTH_EXTENSION` | 1 |
| `L2CAP_REQUEST_NEW_CONN_PARAM` | 0 (harfa nie prosi o zmianę parametrów połączenia) |
| `CFG_LPM_SUPPORTED` | 0 (bez trybów uśpienia; harfa jest zasilana stale) |
| `CFG_DEBUG_BLE_TRACE`, `CFG_DEBUG_APP_TRACE` | 0 (logi wyłączone) |

## 8. Zmiany w kodzie poza CubeMX (bloki USER CODE)

| Plik | Blok | Zmiana | Powód |
|---|---|---|---|
| `Core/Src/main.c` | `USER CODE BEGIN WHILE` | usunięte demonstracyjne mruganie LED z `HAL_Delay(250)` | trzy opóźnienia po 250 ms w każdym obiegu pętli opóźniały obsługę zdarzeń BLE (`MX_APPE_Process`) o 750 ms |
| `STM32_WPAN/App/app_ble.c` | `USER CODE BEGIN PV` | bufor `a_ScanRspData[12]` | dane odpowiedzi na skanowanie |
| `STM32_WPAN/App/app_ble.c` | `USER CODE BEGIN Adv_Request_1` | nazwa `HARFA-XXXX` z `harfa_format_adv_name` i `harfa_device_id`, `hci_le_set_scan_response_data` | wymaganie protokołu 3.0 (sekcja wykrywania) |
| `STM32_WPAN/App/app_ble.c` | `USER CODE BEGIN BLUE_EVT` | `aci_gap_allow_rebond` po `ACI_GAP_BOND_LOST` | ponowne parowanie, gdy telefon usunął harfę z listy urządzeń |
| `STM32_WPAN/App/custom_stm.c` | `..._ACI_GATT_WRITE_PERMIT_REQ_VSEVT_CODE` | `harfa_port_on_rx_write` | odbiór ramki z RX i odpowiedź ATT |
| `STM32_WPAN/App/custom_stm.c` | `USER CODE BEGIN BLECORE_EVT` | `harfa_port_on_tx_pool_available` | wznowienie wysyłania, gdy stos zwolni bufory |
| `STM32_WPAN/App/custom_app.c` | init, połączenie, rozłączenie, CCCD na TX | wywołania `harfa_port_*` | przekazanie stanu połączenia do transportu |
| `Core/Inc/app_conf.h` | `CFG_Task_Id_With_HCI_Cmd_t` | `CFG_TASK_HARFA_TX_ID` | zadanie sequencera wysyłające ramki |

Pliki `harfa_proto.c`, `harfa_link.c`, `harfa_ble_port.c` i `harfa_device.c` oraz ich katalogi nagłówków są dopisane w `CMakeLists.txt`.

**Nazwa `HARFA-XXXX`:** `XXXX` to młodsze 16 bitów `device_id` zapisane czterema wielkimi cyframi szesnastkowymi. Przyjęto `device_id` = UDN chipa (`LL_FLASH_GetUDN()`), czyli ten sam numer, z którego wyprowadzany jest adres BLE. Płytka deweloperska ma UDN `0x00D6569C`, więc nazywa się `HARFA-569C`. Wartość zwraca funkcja `harfa_device_id()` z `App/harfa_device.c`. Komunikat `DEVICE_INFO` nie jest jeszcze wysyłany; przy jego implementacji należy użyć tej samej funkcji, żeby numer zgadzał się z nazwą.

Nazwa trafia do odpowiedzi na skanowanie (Scan Response), a nie do pakietu rozgłoszeniowego, bo ten ma 31 B: flagi (3 B) i UUID usługi (18 B) zajmują 21 B, a nazwa wymaga kolejnych 12 B. Funkcja `Adv_Request` jest wywoływana przy starcie i po każdym rozłączeniu, więc nazwa jest ustawiana przy każdym wznowieniu rozgłaszania. W CubeMX nie da się tego skonfigurować, bo nazwa jest inna dla każdej płytki.

## 9. Project Manager

| Ustawienie | Wartość | Uzasadnienie |
|---|---|---|
| Nazwa / lokalizacja | `harfa_fw` w `firmware/` | firmware obok kodeka protokołu (`firmware/protocol`) |
| Toolchain | CMake | budowanie w VS Code, z terminala i w CI |
| Stack / Heap | `0x1000` / `0x200` | stos powiększony z domyślnego `0x400` (1 KB) do 4 KB z zapasem na obsługę zdarzeń BLE i przyszłą logikę protokołu |
| Biblioteki | kopiowane tylko potrzebne pliki | `Drivers/` i `Middlewares/` są w repozytorium, projekt buduje się bez instalacji CubeMX |
| Keep User Code | włączone | kod w blokach `USER CODE` przetrwa ponowne generowanie |
| Pliki per peryferium | tak (`gpio.c`, `rtc.c`, `ipcc.c`, ...) | czytelniejszy podział kodu |

## 10. Sprzęt i wgrywanie

- Płytkę podłącza się przez gniazdo micro-USB **USB_STL** (ST-LINK). Zworka **JP1** w pozycji **USB_STL** (fabrycznie), czyli zasilanie z tego samego gniazda. Kabel musi przenosić dane, nie tylko zasilanie.
- Budowanie: preset CMake **Debug**, wynik w `build/Debug/harfa_fw.elf`.
- Wykrycie płytki i wgranie (z katalogu `firmware/harfa_fw`):

```powershell
& "$env:LOCALAPPDATA\stm32cube\bundles\programmer\2.24.0+st.1\bin\STM32_Programmer_CLI.exe" -l st-link
& "$env:LOCALAPPDATA\stm32cube\bundles\programmer\2.24.0+st.1\bin\STM32_Programmer_CLI.exe" -c port=swd mode=UR -w build\Debug\harfa_fw.elf -v -rst
```

Ostrzeżenie `File corrupted. Two or more segments define the same memory zone` przy wgrywaniu wynika z układu sekcji w skrypcie linkera ST i nie świadczy o błędzie, o ile weryfikacja kończy się komunikatem `Download verified successfully`.

- Diagnostyka bez resetowania płytki: `-c port=swd mode=HOTPLUG`, np. `-coreReg` (rejestry, w tym PC) albo `-r32 0x20030028 0x30` (wersje FUS i stosu BLE).
- Weryfikacja BLE: w nRF Connect widoczne urządzenie `HARFA-XXXX` z usługą `3CFB0001-…`; włączenie powiadomień na TX uruchamia parowanie Just Works.

## 11. Znane ograniczenia i dalsze kroki

- **Komendy nie są jeszcze obsługiwane.** Każda poprawna ramka dostaje odpowiedź `NOT_READY` (ATT `0x85`, czyli 133 w nRF Connect). Logika sesji i komend to osobne zadanie.
- **Ponowne parowanie** jest dozwolone dla każdego telefonu, który był już sparowany z harfą. Do ponownej oceny razem z obsługą listy zapamiętanych urządzeń.
- **Nazwa GAP** (`HARFA`) różni się od nazwy w skanowaniu (`HARFA-XXXX`). Protokół tego nie reguluje; po połączeniu część telefonów pokazuje nazwę GAP.
- Limit zapamiętanych urządzeń (co najmniej 4, usuwanie najdawniej używanego) nie jest jeszcze zaimplementowany.

## 12. Aktualizacja stosu BLE na CPU2

Potrzebna dla każdej płytki ze stosem innym niż 1.25.0. Wymaga pełnego STM32CubeProgrammer: wersje z VS Code i STM32CubeIDE nie zawierają `0x495_FUS_Operator.bin`.

**Uwaga:** nie odłączać płytki w trakcie, nie włączać Anti-Rollback (nieodwracalne). Adresy dotyczą wyłącznie układu z 1 MB Flash i pakietu FW_WB 1.25.0; dla innych należy je odczytać z `Release_Notes.html` obok binarek.

```powershell
$cli = "C:\Program Files\STMicroelectronics\STM32Cube\STM32CubeProgrammer\bin\STM32_Programmer_CLI.exe"
$bin = "$env:USERPROFILE\STM32Cube\Repository\STM32Cube_FW_WB_V1.25.0\Projects\STM32WB_Copro_Wireless_Binaries\STM32WB5x"
```

| Krok | Polecenie |
|---|---|
| 1. Uruchomienie FUS | `& $cli -c port=swd -startfus` |
| 2. Odczyt wersji FUS | `& $cli -c port=swd mode=HOTPLUG -r32 0x20030030 1` |
| 3. Usunięcie starego stosu | `& $cli -c port=swd mode=UR -fwdelete` |
| 4. FUS 2.2.0 | `& $cli -c port=swd mode=UR -fwupgrade "$bin\stm32wb5x_FUS_fw.bin" 0x080EE000 firstinstall=0` |
| 5. Kontrola FUS | `& $cli -c port=swd mode=UR -fusgetstate`, potem krok 2 |
| 6. Stos 1.25.0 | `& $cli -c port=swd mode=UR -fwupgrade "$bin\stm32wb5x_BLE_Stack_full_fw.bin" 0x080D0000 firstinstall=0` |
| 7. Uruchomienie stosu | `& $cli -c port=swd mode=UR -startwirelessstack` |
| 8. Ponowne wgranie `harfa_fw.elf` | sekcja 10 |

- Krok 4 wykonuje się tylko przy FUS 1.2.0 (`01020000`). Przy 2.2.0 (`02020000`) należy go pominąć, a starszy FUS najpierw zaktualizować do 1.2.0 według `Release_Notes.html`.
- Do kroku 6 można przejść dopiero, gdy krok 5 pokaże `FUS_STATE_IDLE` i `02020000`.
- Krok 8 jest konieczny, bo `-startfus` nadpisuje początek naszego firmware'u.
- Kontrola końcowa (`-r32 0x20030028 0x20`, `mode=HOTPLUG`): pod `0x2003002C` jest `02020000`, a pod `0x20030038` wartość zaczynająca się od `0119`.
- Po aktualizacji trzeba usunąć harfę z listy sparowanych urządzeń w telefonie i sparować ją ponownie.

## 13. Transport ramek RX/TX

| Plik | Rola |
|---|---|
| `firmware/protocol/v3/harfa_proto.c` | kodek: ramka ↔ komunikat |
| `firmware/transport/harfa_link.c` | logika: kolejka, `seq`, stan połączenia, kody ATT; bez zależności od STM32 |
| `firmware/harfa_fw/App/harfa_ble_port.c` | adapter: zdarzenia i funkcje stosu ST |

Podział pozwala testować logikę na komputerze, bez płytki.

- **Odbiór:** każdy zapis do RX od razu dostaje odpowiedź ATT. Notyfikacje wysyła osobne zadanie sequencera, więc odpowiedź zawsze wychodzi pierwsza.
- **Kolejka:** 16 ramek. Przy przepełnieniu wypada najstarszy `STRING_EVENT`; jeśli nie ma żadnego, odrzucana jest nowa ramka.
- **Bez włączonych notyfikacji na TX** ramki są odrzucane, a nie odkładane na później.
- **Brak buforów w stosie:** wysyłanie czeka na `ACI_GATT_TX_POOL_AVAILABLE`, a ramki zostają w kolejce.
- **Rozłączenie** czyści kolejkę, `seq` i stan CCCD.

Testy wymagają `gcc` i `make` (Windows: MSYS2 UCRT64). Uruchamia je też workflow `firmware-ci.yml`.

```bash
make -C firmware/protocol/v3/test test
make -C firmware/transport/test test
```
