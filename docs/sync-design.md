# Server, synchronizace a web — návrh

Stav: návrh schválený k rozpracování (2026-12-11). Implementace po etapách níže.

## Cíle

- Vlastní nebo oficiální server, režim pro jednoho i více lidí.
- Synchronizace **všech** dat z mobilu včetně účtenek a příloh.
- End-to-end šifrování: server ani jeho správce data nepřečte. Přenos jen přes HTTPS.
- Web s plnou editací jako na mobilu, rozložení pro velké obrazovky.
- Server nenáročný (Python teď, PHP později), bez vlastní logiky nad daty.

## Architektura v kostce

```
Android (Room, klíče)  ─┐                    ┌─ Web (TypeScript + :shared JS, IndexedDB)
                        ├─ HTTPS ─ Server ───┤
Tablet / další telefon ─┘   (jen šifrované   └─ (lehký TS web, volitelně)
                              balíčky + auth)
```

Server je hloupý sklad: ukládá zašifrované záznamy a soubory, hlídá přihlášení, kvóty a pořadí změn.
Veškeré dešifrování, výpočty a editace běží v klientech.

## 1. Změny v aplikaci (příprava DB)

- **Hotovo (DB v21, `data/SyncMeta.kt`):** entity a DAO zůstaly beze změny. Vedle nich je tabulka
  `sync_meta(tbl, localId, uid, updatedAt, deletedAt, dirty)`, kterou udržují SQLite triggery
  (AFTER INSERT/UPDATE/DELETE na každé synchronizované tabulce, zachytí i kaskádové mazání):
  - `uid` — UUID v4, vygenerované i pro existující řádky v migraci; REPLACE a obnova zálohy se stejnými
    `id` ho zachovají,
  - `updatedAt` — čas změny v ms (HLC se dopočítá v synchronizační vrstvě),
  - `deletedAt` — tombstone smazaného řádku (fyzicky se metadata smažou až po potvrzené synchronizaci
    a lhůtě 90 dní),
  - `dirty` — změna čeká na odeslání; synchronizace ho nuluje i po zapsání změn ze serveru.
- Lokální `id: Long` zůstává kvůli stávajícímu kódu a cizím klíčům. V synchronizačním formátu se odkazy
  (`accountId`, `categoryId`, `parentId`, …) překládají na `uid`.
- Účtenky a přílohy: v DB zůstávají absolutní cesty (používá je ~45 míst v kódu). Synchronizační vrstva
  posílá jen název souboru a při zápisu ze serveru ho převede na cestu v `filesDir/receipts` daného zařízení.
- Synchronizace se týká všech tabulek, které zálohuje `Backup.kt` (účty, typy, kategorie, pohyby a položky,
  osoby, dluhy a jejich historie a importy, plány a jejich výjimky a změny cen, kurzy, cíle, poznámky,
  widgety dashboardu, aliasy).

### Nastavení: sdílená vs. jen pro zařízení

| Sdílená (synchronizují se) | Jen pro zařízení |
|---|---|
| `defaultCurrency`, `budgetStartDay`, `decimalMode` | `appLock`, `theme`, `dynamicColor` |
| `accountGroup`, `accountSort`, `autoRates` | `floatingCalc`, `notifications` |
| `totalGreen`, `totalRed`, `thresholdsSet`, `optimistic`, `overview` | `autoBackup`, `backupFolder` |
| `reminderDays`, `vatRates` (upravené sazby DPH), `calendarAccounts`, `closedMonths` (uzavřené měsíce), `dismissedAlerts` (skrytá upozornění na neobvyklé platby), `webNav` (rozložení menu na webu, telefon ho jen zachovává), `appIcon` (barva ikony, na webu i barvy rozhraní; v telefonu se ikona změní při dalším spuštění) | `widgetAccounts`, `quickActions`, nastavení synchronizace |

Sdílená nastavení se synchronizují jako jeden záznam `settings` se slučováním po polích.
Nákupní seznam je další záznam v kolekci `shared` (uid `…0004`): každá věc je jedno pole, takže se změny z telefonu a webu spojí.
Dashboard má dvě rozložení: **telefon** a **velká obrazovka** (web, tablet). Každé se synchronizuje mezi
zařízeními stejného typu.

## 2. Šifrování

### Přenos
- Povinné HTTPS. Výjimka jen pro `localhost` a privátní adresy (192.168.x, 10.x, …) s viditelným varováním.
- Oficiální servery: volitelný pinning veřejného klíče certifikátu (uvedený v podepsaném seznamu serverů).

### Data (E2E)
- Knihovna: libsodium (Android: lazysodium / Kotlin MP binding; web: libsodium.js / WASM).
- **Hlavní klíč (MK):** náhodných 256 bitů, šifruje všechna data. Nikdy neopustí klienta nezašifrovaný.
- **Z hesla:** `Argon2id(heslo, salt)` → 64 B → rozdělit na
  - `authKey` — posílá se serveru jako „heslo“ (server ho ještě jednou hashuje Argon2id),
  - `kek` — šifruje MK; server dostane jen `wrap(MK, kek)`.
- **Záznamy:** XChaCha20-Poly1305, nonce náhodný, AAD = `tabulka|uid|verze formátu` (nejde prohodit balíčky).
- **Soubory (účtenky):** secretstream XChaCha20-Poly1305 po blocích; ID souboru = HMAC(MK, SHA-256 obsahu)
  → deduplikace bez prozrazení obsahu serveru.
- **Klíč pro obnovení:** druhý obal `wrap(MK, recoveryKey)`. Zobrazení jako text (skupiny znaků
  s kontrolním součtem) i QR, tisk (systémový tisk / PDF), uložení do souboru, kopírování.
  Před dokončením si aplikace nechá opsat několik znaků jako potvrzení.
- **Změna hesla:** jen nový obal MK, data se nepřešifrovávají.
- **Přidání zařízení:** QR z přihlášeného zařízení (jednorázový kanál, X25519) — přenese MK bez zadání hesla.
- **Formát je jazykově nezávislý a verzovaný** (`v1`), s testovacími vektory v repozitáři — aby ho šlo
  implementovat v Kotlinu, TypeScriptu, Pythonu (nástroj `verify`) i PHP.

### Kontrola šifrování
- Obrazovka **Stav zabezpečení:** HTTPS + certifikát, E2E zapnuto, otisk klíče, počet nešifrovaných položek
  (musí být 0), tlačítko „Ukaž, co vidí server“ (stáhne surový záznam a zobrazí ho).
- Serverový příkaz `accountant-server verify`: projde DB a soubory a ověří, že vše je ve formátu šifrovaného
  balíčku (hlavička, délky, žádný čitelný JSON).

## 3. Synchronizace

### Protokol
- Záznam na serveru: `(user/vault, collection, uid, seq, deleted, ciphertext)`.
  `seq` je serverový čítač změn rostoucí v rámci trezoru.
- `POST /sync/push` — dávka změněných záznamů od posledního úspěšného pushe (s `baseSeq`).
- `GET /sync/pull?since=<seq>` — změny od daného čísla, stránkovaně.
- Konflikty: HLC, vyhrává novější úprava **po polích** (klient porovná dešifrovaná pole). Přepsané hodnoty
  jdou do lokální **historie konfliktů** viditelné v aplikaci.
- Soubory: `PUT/GET /blobs/{id}`, nahrávají se zvlášť a znovu se nahrávají po částech při přerušení.
  Na webu se stahují až při otevření.
- Veřejné odkazy na faktury: `PUT/DELETE /v1/vaults/{vault}/public/{id}` (`?expires=` unixový čas konce platnosti) a bez přihlášení
  `GET /v1/public/{id}` (404 zrušeno, 410 vypršelo). Dokument je obálka `KIND_PUBLIC = 0x04` s kontextem `pub:{id}`,
  šifrovaná vlastním klíčem faktury (ne klíčem trezoru). Odkaz `{server}/f/{id}#{klíč}`: klíč za `#` prohlížeč na server
  neposílá; klíč je jinak jen v šifrovaných datech uživatele (pole faktury `publicKey`). Web stránku `/f/{id}` dešifruje
  a zobrazí v iframe bez skriptů. Aplikace dokument nahraje znovu po každé synchronizaci, když se změnil.

### Kdy se synchronizuje
- Zapnuto/vypnuto, **jen přes Wi-Fi**, jen při nabíjení, interval (15 min / 1 h / jen ručně).
- Zvlášť volba **účtenky jen přes Wi-Fi** (data i přes mobilní data, fotky ne).
- Po lokální změně krátké zpoždění (debounce) a odeslání, pokud to podmínky dovolí (WorkManager).
- **Tlačítko Synchronizovat** v menu Více a jako rychlá akce v liště dashboardu (rozšíření `QuickActions`).
- Ikonka stavu: synchronizováno / čeká / chyba.

### Obrazovka Stav synchronizace (menu Více)
- Poslední úspěšná synchronizace, co čeká na odeslání (záznamy, účtenky, velikost).
- Chyby a konflikty (s detailem), server a jeho verze, využité místo / kvóta.
- Seznam zařízení a relací (odhlášení na dálku).
- Odkaz na Stav zabezpečení, tlačítko Synchronizovat teď.

## 4. Server (Python)

- FastAPI + uvicorn, SQLite (výchozí) nebo PostgreSQL, soubory na disku (nebo S3 kompatibilní úložiště).
  Cíl: desítky MB RAM v klidu.
- Instalace: Docker image a `pip install accountant-server`, konfigurace jedním souborem (TOML/env).
- Týž proces servíruje statický web.
- **Režim:**
  - `single` — první registrovaný účet je vlastník, pak se registrace zavře.
  - `multi` — otevřená registrace nebo pozvánky, kvóty, správcovský panel (účty, místo, blokace).
    Správce data nevidí.
- `GET /.well-known/accountant` → název, verze, režim, otevřená registrace, schopnosti
  (`webClients`, `minAppVersion`, `maxUpload`, …).
- Bezpečnost: rate limit přihlášení, 2FA (TOTP), záznam přihlášení, rotace tokenů (krátký access +
  refresh token vázaný na zařízení), smazání účtu se všemi daty.
- Zálohy serveru: návod / příkaz pro snapshot (data jsou šifrovaná, zálohy jsou bezpečné kopírovat kamkoliv).
- API popsané v OpenAPI. PHP verze = stejné API a stejné testy.

## 5. Volba serveru v aplikaci

- Seznam oficiálních serverů: podepsaný JSON (Ed25519, veřejný klíč zabudovaný v aplikaci), stahovaný
  z repozitáře; obsahuje název, URL, region, pinning, poznámku.
- Pole pro vlastní URL. Před připojením se ukáže info z `/.well-known/accountant` (režim, verze, HTTPS).
- **Přepnutí serveru:** data jsou vždy lokálně → nahrají se na nový server; ze starého volitelně smazat účet.

## 6. Web

### Technologie
- Výchozí: **Compose Multiplatform (Wasm)**. Doménová logika (zůstatky, plány, dluhy, kurzy, CSV)
  a šifrovací formát v **sdíleném KMP modulu**, obrazovky co nejvíc sdílené s aplikací.
- Úložiště na webu: data v paměti + šifrovaná kopie v IndexedDB (offline, rychlý start). Room se na webu
  nepoužije; sdílený modul pracuje přes rozhraní repozitářů.
- Známé mínusy: první stažení jednotky MB, text kreslený na plátno (horší Ctrl+F a označování),
  vyžaduje WasmGC (Chrome/Edge/Firefox ~2023+, Safari 18.2+). Stabilitu Compose pro web ověřit před etapou W.

### Přepínač na TypeScript web (volitelná varianta)
- Protože API i šifrovací formát jsou jazykově nezávislé a mají testovací vektory, jde přidat **lehký web
  v TypeScriptu** jako druhého klienta.
- Přepínač:
  - na serveru `web.clients = ["compose", "lite"]` a `web.default = "compose"`,
  - ve webu odkaz „Přepnout na lehkou verzi“ / zpět, volba se pamatuje v prohlížeči.
- Rozsah lehké verze: rychlý přehled, seznamy, přidání a úprava pohybů, nahrání účtenky. Složité editory
  (plány, dluhy, nastavení) jen v Compose verzi — jinak by se logika udržovala dvakrát.
- Pravidlo: lehká verze nesmí zapisovat pole, kterým nerozumí → zachovává neznámá pole záznamu beze změny.

### Rozložení pro velké obrazovky
- Postranní menu místo spodní lišty, dashboard jako mřížka widgetů ve více sloupcích.
- Seznam + detail vedle sebe (pohyby, dluhy, plány, účtenky).
- Tabulky s řazením, filtrem, hromadnými úpravami; klávesové zkratky; přetažení účtenky myší.
- Stejná rozložení použije Android tablet (window size classes).
- OCR účtenek zůstává na telefonu: web účtenku přijme a označí „čeká na zpracování“, zpracuje ji první
  synchronizovaný telefon.
- Automatické zamčení po nečinnosti, po odhlášení se smaže IndexedDB.
- PWA (instalace webu jako aplikace).

### Import zálohy na webu
- Přetažení ZIP zálohy z aplikace do prohlížeče → rozbalení, převod na záznamy, **zašifrování v prohlížeči**,
  nahrání. Server nešifrovaná data nevidí.
- Volba **nahradit vše** / **sloučit** (slučuje podle `uid`; staré zálohy bez `uid` → nové `uid`).
- Upozornění, že ZIP sám šifrovaný není a je vhodné ho smazat.
- Totéž v aplikaci: první nahrání na server ze stávajících dat.

## 7. Další funkce

- Historie verzí a obnovení stavu k datu (klient drží posledních N verzí záznamu, server drží smazané 90 dní).
- **Sdílený rozpočet domácnosti:** víc uživatelů nad jedním trezorem; MK trezoru zašifrovaný pro každého člena
  (X25519). Implementace později, ale formát s trezory (`vault`) počítá od začátku.
- Kontrola kompatibility: `minAppVersion` ze serveru, verze formátu v každém balíčku; starší klient
  neznámou verzi needituje.
- Export a smazání všech dat (GDPR).

## Etapy

| # | Etapa | Obsah | Hotovo když |
|---|---|---|---|
| D ✅ | Příprava DB | `sync_meta` + triggery, migrace 20→21 | migrace prošla na emulátoru, triggery ověřené |
| K ✅ | Šifrovací formát | `docs/crypto-format.md`, Python reference + vektory, `CryptoV1.kt` (Android, libsodium); UI klíče pro obnovení (QR, tisk, soubor) až v etapě A, do KMP modulu v etapě L | testy vektorů zelené (Python 6, Android 7) |
| S ✅ | Server Python | `server/`: API v1, auth + 2FA + obnova klíčem, režimy single/multi + pozvánky, záznamy s konflikty (baseSeq), soubory, kvóty, `/.well-known`, CLI (verify, users, invite, purge), Docker + Caddy | 13 testů API, ~50 MB RAM; Docker obraz zatím neověřen |
| A ✅ | Sync v aplikaci | rozdělení nastavení, cesty účtenek, push/pull, konflikty, WorkManager, nastavení, tlačítko + rychlá akce, Stav synchronizace, Stav zabezpečení, volba serveru; soubory jako bloby podle obsahu + kolekce `files` (uid z názvu klíčem), na Wi-Fi stáhne vše, jinak až při otevření | SyncE2ETest (2 testy: data, soubory) proti skutečnému serveru, `verify` OK |
| L ✅ | Sdílená logika | modul `:shared` (Android + wasmJs): CryptoV1 (libsodium přes ionspin / libsodium.js), Merge, SyncSchema, SyncServers; doménová logika (java.time/BigDecimal) se přenese průběžně v etapě W podle potřeby webu | vektory zelené na Androidu (7) i ve Wasm (7), MergeTest ve Wasm, SyncE2ETest OK |
| W1 ✅ | Web Compose: základ | modul `:web` (Compose 1.13 Wasm), server ho servíruje (`web_dir`), přihlášení + dešifrování v prohlížeči, data v paměti, slučování jako v aplikaci, přehled (zůstatky, skupiny), pohyby seznam + editor vedle sebe (založení, úprava, smazání) | pohyb z webu přijal telefon (SyncE2ETest#webAccount), úprava z telefonu vidět na webu |
| W2 ✅ | Web: další editory | obecný formulář řízený popisem polí (`web/.../Forms.kt`, `Specs.kt`): účty, kategorie, plány, lidé, dluhy (s historií), cíle, poznámky, sdílená nastavení; mazání s pravidly aplikace (CASCADE, odpojení odkazů); účtenky a přílohy pohybu: zobrazení (dešifrování v prohlížeči), nahrání z počítače | záznamy z webu přijal telefon (SyncE2ETest#webRecords), účtenka z telefonu vidět na webu |
| W3 | Web: offline a instalace | šifrovaná kopie v IndexedDB, zamčení po nečinnosti, PWA, import ZIP zálohy | |
| T1 ✅ | Web v TypeScriptu: základ | `webapp/` (Vite, Svelte 5, TS). Nahrazuje Compose web (W1–W2), který zůstane do dohnání funkcí. Šifrování (vektory `docs/crypto-vectors-v1.json`), kalkulačka a formát částek (vektory z aplikace `docs/calc-vectors.json`, generuje `CalcVectorsTest`), synchronizace + šifrovaná offline kopie v IndexedDB, kurzy ČNB přes server (`/v1/rates/cnb`), Přehled z `dashboard_widgets`, Pohyby v plném rozsahu (filtry, položky, štítky, ID, převody v cizí měně, účtenky, přílohy) | 128 testů (vektory); pohyb upravený na webu přijal telefon (SyncE2ETest#webAccount s webTags/webItem) |
| S1 ✅ | Sdílená logika: kalkulačka, peníze, svátky | `calc/*`, `money/Money`, `CzechHolidays` přesunuty do `:shared` (commonMain). `Decimal`/`LocalDate` jsou expect třídy: na Androidu typealias na `BigDecimal`/`java.time.LocalDate` (aplikace beze změny), na webu vlastní implementace. Cíl `js` sestaví knihovnu `accountant-shared` (@JsExport fasáda `web/WebApi.kt`), kterou `webapp/` používá místo TS kopií | vektory `docs/calc-vectors.json` projdou na JVM, JS i Wasm; 86 testů aplikace, 128 testů webu, krypto testy v emulátoru |
| S2 ✅ | Sdílená logika: entity, plány, rozpočty, cíle, dluhy, výhled | Entity (anotace Room 2.8 jsou multiplatformní; DAO a databáze zůstaly v aplikaci), `FinanceState`, `Schedule`, `Recurring`, `Forecast`, `Budgets`, `Goals`, `DebtDue`, `MoneyFlow`, `MonthlyReport`, `NoteRefs`, `Prices`, `ItemNames`, `Logic` a `Ledger` (zůstatky z `BankImport`) v `:shared`. Datum: rozšíření se jmény java.time (na Androidu přímo java.time), rozsahy jako `DateRange` | testy logiky přesunuté do `commonTest` projdou na JVM (40), JS a Wasm (47); 53 testů aplikace; 11 testů v emulátoru včetně sync E2E; schéma Room beze změny |
| T2 ✅ | Web: účty, typy, kategorie, lidé a dluhy | Záznamy → sdílený `FinanceState` (`sync/RecordModel`, JS fasáda `WebModel`): zůstatky, `@odkazy`, součty dluhů (`DebtMath`), splatnost a texty historie (`DebtLog`) počítá stejný kód jako aplikace. Účty se seskupením a řazením ze sdíleného nastavení, detail, oprava zůstatku, editor s vlastními poli typu; typy účtů; strom kategorií s rozpočtem; lidé, položky s rozpisem, splátky, splatnost, zaplaceno, historie. Mazání kopíruje kaskády aplikace | `RecordModelTest` (JVM 41, JS 48); 53 testů aplikace; 11 testů v emulátoru; ručně v prohlížeči: oprava zůstatku, dluh s rozpisem a splatností, splátka k položce, historie |
| T3 ✅ | Web: plány, rozpočty, cíle | Výskyty plánů, vzorce (`PlanAmount` ve sdíleném kódu, aplikace ho používá také), rozpočty a průběh cílů počítá `WebModel`. Plány: seznam s filtry a vyřízenými, termíny ±60 dní, detail (pauza, navázané plány, historie ceny, termíny), potvrzení termínu (pohyb + rozpis), zrušení / posun / jiná částka termínu, editor včetně navázání na výplatu; smazání osamostatní navázané plány. Rozpočty po měsících s posunutým začátkem; cíle podle účtu nebo ručně. Bez: kurz ze dne splatnosti při potvrzení, automatické potvrzování (jen aplikace), QR platba | shared JVM 41 / JS 48; 53 testů aplikace; 11 v emulátoru; ručně v prohlížeči: potvrzení a zrušení termínu, plán se vzorcem (21 prac. dní × 1200), převod po výplatě a jeho osamostatnění, rozpočet, cíl |
| T4 ✅ | Web: kalendář, výhled, poznámky, nastavení | Zůstatky po dnech a výhled ve sdíleném kódu (`DayProjection`, `ForecastRun`; aplikace je používá také), na webu přes `WebModel.calendar/forecast/refOptions`. Kalendář: mřížka měsíce s barvami podle hranic, optimistický zůstatek, svátky, výpis dne (zůstatky, plány, pohyby), rozsah účtů ve sdíleném `calendarAccounts` (`uids:`). Výhled 30–365 dní s grafem, nejnižším bodem a běžnou útratou. Poznámky s výpočty po řádcích, odkazy @/$, připnutím a automatickým ukládáním. Nastavení: sdílené klíče (měna, desetinná čárka, kurzy, začátek rozpočtu, upozornění, hranice barev, optimisticky) | `DayProjectionTest` (JVM, JS); 53 testů aplikace; 11 v emulátoru; ručně v prohlížeči: kalendář, výhled (varování pod hranicí), poznámka s měnou a @účtem, smazání, hranice v nastavení |
| T5 ✅ | Web: zbylé dlaždice přehledu a statistiky | Dlaždice Výhled, Čeká na potvrzení, Nejbližší platba, Rozpočty, Spořicí cíle, Očekávané splátky. Statistiky: měsíční přehled (HTML ze sdíleného `MonthlyReport`, náhled, stažení, otevření v kartě), tok peněz (Sankey; `MoneyFlow.build` + `layout` ve sdíleném kódu), ceny (`Prices`: hledání bez diakritiky, srovnání obchodů, nákupy), opakované pohyby (`Recurring.detect`, plán z historie s navázáním pohybů, skrytí jen v prohlížeči jako v aplikaci). Vše přes `WebModel` | 43 testů shared JVM, 50 JS, 53 aplikace, 11 v emulátoru, 128 web; ručně v prohlížeči: všechny nové dlaždice, přehled prosince, tok peněz, ceny mléka ve dvou obchodech, plán ze 4 plateb |
| T6 ✅ | Web: PWA, zamčení, import zálohy | Instalace jako aplikace (manifest, ikony, service worker: `assets/` z cache, stránka nejdřív ze sítě, API nikdy). „Zapamatovat zařízení“: přihlášení a zabalený klíč (`wrapPassword` + parametry KDF) v localStorage, klíč trezoru jen v sessionStorage → nové okno nebo zamčení chce jen heslo, klíč se rozbalí v prohlížeči bez serveru. Zamčení tlačítkem a po nečinnosti (1–60 min, nastavení prohlížeče). Import ZIP/JSON zálohy z aplikace (`lib/backup.ts`: id → uid, cesty → názvy, bool → 1/0, seznamy a mapy → JSON jako `RecordCodec`), nahrání příloh, pak nahrazení dat; vzorek `docs/backup-sample.json` generuje `BackupSampleTest`. Smazán Compose modul `web/` a cíl `wasmJs` v `:shared` | 132 testů webu (4 nové pro zálohu); ručně: přihlášení se zapamatováním, zamčení, nové okno → heslo, špatné heslo, zamčení po 1 min nečinnosti, import ZIP (zůstatek, archivovaný účet, dlaždice, účtenka, nastavení); service worker ve vestavěném prohlížeči aplikace registrovat nejde → neověřeno |
| V1 ✅ | Web: vzhled | Barva ikony (`appIcon`) je sdílené nastavení: na webu z ní vzniknou barvy rozhraní (`--seed`, relativní barvy OKLCH + `light-dark()`), ikona v záložce i barva lišty; světlý / tmavý režim jen v prohlížeči. Přepínače místo zaškrtávátek, vlastní rozbalovací výběr (`Pick`: plovoucí nabídka, hledání, ikona výběru) místo všech `<select>`, nahrávání přetažením / klikem / ze schránky (`DropZone`) s náhledy příloh, ikony u tlačítek (`Icon`), tenké posuvníky a samostatné rolování obsahu a editoru | web 132 testů, aplikace, 11 v emulátoru; ručně: fialová ve světlém i tmavém režimu, výběr měny s hledáním, nahrání přílohy výběrem i přetažením, editor roluje bez posunu stránky |
| V2 ✅ | Web: editor poznámek | Jedno pole: čísla řádků, obarvený text (průhledné textarea nad ním) a výsledek u každého řádku v jedné mřížce (sedí i při zalomení); napovídání u kurzoru (@účty, $součty, proměnné, funkce, měny) se šedým dokončením (Tab / →), lišta operátorů, nápověda, klik na výsledek zkopíruje. Obarvení je sdílené (`NoteSyntax` v `:shared`, používá ho i aplikace). Oprava: místní změny se ukládají do offline kopie hned (dřív až při synchronizaci, obnovení stránky je mohlo ztratit) a odešlou se do 2 s | web 132, shared NoteSyntaxTest, aplikace, 11 v emulátoru; ručně: psaní, napovídání, zalomení, chyba řádku, světlý i tmavý režim, poznámka přežije obnovení stránky |
| V3 ✅ | Web: úpravy přehledu | Režim úprav: přidání dlaždice (všech 18 typů s popisem), nastavení v dialogu se živým náhledem (nadpis, účty, období, zobrazení, poznámka a hodnota, počty, dny, šířka a výška), přesun tažením za úchyt nebo šipkami, velikost tažením rohu (přichytává se na mřížku), smazání s potvrzením; výchozí rozložení se při první úpravě uloží. Dlaždice je samostatná komponenta (`WidgetTile`) s ikonou v hlavičce. Oprava: výběr účtů dlaždice (`accounts`: `ids:` v telefonu) se při synchronizaci a importu zálohy převádí na `uids:` | web 132, aplikace, 11 v emulátoru (SyncE2ETest ověřuje i `accounts`); ručně: přidání, nastavení s náhledem, změna velikosti a přesun myší, šipky, smazání, rozložení po obnovení stránky |
| V4 ✅ | Web: import z banky a dluhů, export dluhů | Logika importu výpisu (`BankCsv`, `BankImport`, `AirBankPdf`), CSV dluhů (`DebtCsvImport`) a exportu dluhů (`DebtExport`) přesunuta do `:shared` (dekódování bajtů zůstalo v aplikaci jako `DebtCsvImport.decode`); testy v `commonTest`. Web: import CSV výpisu z libovolné banky (účet → sloupce s náhledem → spárování s pohyby a plány, úprava řádků, kontrola konečného zůstatku s opravou → zápis s ID z banky; opakovaný import pozná duplicity), import dluhů osoby z CSV se seznamem importů a vrácením, export dluhů (HTML / CSV s vlastními sloupci / JSON, náhled, stažení), historie jedné položky dluhu. PDF výpis Air Bank zůstává jen v telefonu | web 132, sdílené testy na JS i Androidu, aplikace, 11 v emulátoru; ručně: import výpisu (odhad sloupců, chybný řádek, oprava zůstatku, duplicity při opakování), import a vrácení dluhů, historie položky, export s náhledem |
| V5 ✅ | Web: stav synchronizace, zabezpečení, změna hesla | Stránka `#/synchronizace` (odkaz ze stavového řádku a z Nastavení): tento prohlížeč (poslední synchronizace, neodeslané změny, chyba), server (verze, režim, využité místo, dvoufázové ověření), přihlášená zařízení s odhlášením, posledních 50 přihlášení, konflikty (web je nově zapisuje jako `sync_conflicts` v aplikaci: pole, ponechané a přepsané hodnoty; šifrovaně v IndexedDB, max. 200). Zabezpečení: kontrola šifrování dat na serveru, HTTPS, otisk klíče, co server vidí. Změna hesla (`PUT /v1/account/password` s `currentAuthKey`): staré heslo se ověří rozbalením uloženého klíče, klíč trezoru se zabalí novým, ostatní relace server zruší; aplikace tuto volbu zatím nemá | web 132; ručně: stav a zařízení, odhlášení zařízení, konflikt (zapsání, přežije obnovení stránky, vymazání), kontrola šifrování, změna hesla (špatné současné heslo odmítnuto; nové funguje pro odemknutí i přihlášení na serveru, klíč trezoru beze změny) |
| V6 ✅ | Web: kurzy, export zálohy, mobilní rozložení | `#/kurzy`: lístek ČNB (stažení přes server, JPY/HUF za 100) a `#/kurzy/<kód>` s vývojem kurzu (den/týden/měsíc/rok, graf s najetím, min/max); historie z nového `GET /v1/rates/cnb/{rok}` (server roční soubor ČNB cachuje, letošní obnoví po 6 h; web uplynulé roky drží v localStorage). Export zálohy v Nastavení: ZIP ve formátu aplikace (`data.json` skládá sdílený `WebBackup` – uid → čísla, neplatné odkazy → null, `uids:` → `ids:`; přílohy trezoru do `receipts/`), ověřeno testem v aplikaci (`WebBackupImportTest`). Mobil: ikony v přepínačích vedle textu, hlavička osoby s akcemi na dalším řádku, spodní lišta se 4 položkami + „Více“, žádné vodorovné posouvání na 375–1264 px. |
| V7 ✅ | Web: hledání účtenky podle kódu, zapomenuté heslo | `#/uctenka` (tlačítko „Účtenka“ v Pohybech): kód napsat, nebo přečíst z fotky přes `BarcodeDetector` (Chrome na Androidu/macOS); prohledá synchronizované `<fotka>.json` (ReceiptMeta) stejným pravidlem jako `ReceiptStore.findByCode` a ukáže fotku, platby, dluhy a položky. Přihlášení: „Zapomenuté heslo?“ – klíčem pro obnovení (`/v1/auth/recover`) se rozbalí klíče trezorů a zabalí novým heslem (`PUT /v1/account/password`, relace s rozsahem recovery), pak se web přihlásí novým heslem (s TOTP vyzve ke kódu). |
| V8 ✅ | Správa serveru na webu | Admin je první registrovaný uživatel (u starší databáze bez admina ho `db.init` doplní). `/v1/admin/*` (jen `is_admin`): přehled (verze, doba běhu, disk, velikost DB a souborů, uživatelé, relace, neúspěšná přihlášení 24 h), uživatelé (místo, záznamy, soubory, poslední aktivita, kvóta, blokace = odhlášení, správce, odhlásit všude, smazání; sám sebe zablokovat/odebrat/smazat nejde), pozvánky (vytvořit/smazat), log přihlášení. Tabulka `server_settings`: oznámení pro uživatele (`message`, `messageLevel` v `/.well-known`, web ho ukáže nahoře) a registrace open/invite/closed v režimu multi (přebíjí konfiguraci). Web `#/sprava` (odkaz v Nastavení jen pro správce). |
| V9 ✅ | Oznámení v aplikaci, stav synchronizace ikonkou | Aplikace: obrazovka Synchronizace ukazuje oznámení správce (`message`/`messageLevel` z `/.well-known`, i před přihlášením u informací o serveru). Ikona „Synchronizovat“ v liště přehledu má štítek se stářím poslední synchronizace (`syncAgeShort`: 5s, 3m, 2h, pak datum „12. 12.“), při chybě červený křížek. Web na mobilu (≤ 700 px) místo textu „Synchronizováno …“ ukazuje stejný štítek u ikony synchronizace (`ageShort`), plný text je v popisku. |
| T2 | Web TS: účty, kategorie, lidé a dluhy | obrazovky podle aplikace (detail účtu, typy a vlastní pole, skupiny; historie dluhů, splátky, rozpisy, splatnost) | |
| T3 | Web TS: plány | rozvrh (Schedule, Recurring), výjimky, pozastavení, vzorce, potvrzování; dlaždice Výhled, Čeká, Nejbližší platba | vektory rozvrhu z aplikace |
| T4 | Web TS: rozpočty, cíle, poznámky, statistiky, kalendář | + dlaždice Rozpočty, Cíle, Splátky; úprava dlaždic Přehledu | |
| P | PHP server (později) | stejné API | prochází stejné integrační testy |

## Otevřené otázky

- Oficiální servery: kdo je provozuje, kde se hostuje seznam.
- Limity (velikost účtenky, kvóta na uživatele) pro režim `multi`.
