# Accountant — specifikace

Osobní Android aplikace na správu peněz, dluhů a plánovaných plateb. Jeden telefon, plně offline
(výjimka: stažení kurzů ČNB na tlačítko Sync). Jazyk UI: čeština.

## Technologie
- Kotlin, Jetpack Compose, Material 3, min SDK 26
- Room (lokální DB), WorkManager (zálohy, notifikace), DataStore (nastavení)
- CameraX + ML Kit Text Recognition (on-device) pro skener účtenek
- Glance pro widget na plochu
- Částky jako `Long` v nejmenší jednotce měny (haléře), nikdy `Double`
- Vlastní parser výrazů pro poznámky

## 1. Účty a majetek
- **Typy účtů s editorem:** typ = šablona vlastních polí (text, číslo, IBAN/číslo účtu, datum,
  výběr ze seznamu – např. pole „Banka“ s možnostmi Air Bank, Fio, ČSOB…; seznam jde upravit).
  Předvolené: Banka (číslo účtu, IBAN), Hotovost, Spořicí, Investice, Krypto, Stravenky, Jiné.
- **Výchozí měna** aplikace je v Nastavení (výchozí hodnota CZK); do ní se přepočítávají všechny přehledy
  kurzem ČNB.
- Účet: název, typ + hodnoty polí, vlastní ikona (výchozí = ikona typu), vlastní měna (předvyplní se výchozí měna aplikace),
  barva, počáteční zůstatek, příznak **„zobrazit v přehledu a kalendáři“**.
- Zůstatek = počáteční stav + pohyby. Akce „Opravit zůstatek“ vytvoří opravný pohyb.

## 2. Pohyby
- Druhy: výdaj, příjem, převod mezi účty (převod se nepočítá jako výdaj ani příjem).
- Kategorie s barvou, lze je zanořovat (Jídlo → Restaurace).
- Výdaj může mít **položky účtenky** (název, cena, volitelně vlastní kategorie).
- **Skener účtenek:** fotka → ML Kit → heuristický rozpad řádků na název + cena → editor se zobrazením
  fotky a seznamu vedle sebe pro opravu a doplnění.

## 3. Lidé a dluhy
- Seznam osob; u osoby dvě **oddělené** sekce přepínané volbou: **„Dluží mně“** a **„Dlužím já“**.
  Sekce se nesčítají dohromady.
- Položka dluhu: název, částka, datum, poznámka, volitelný rozpis (podpoložky s částkami).
- Splátka = nová položka se zápornou částkou, volitelně propojená s původní položkou.
- Příznak „zaplaceno“ je jen informační, na výpočtu zůstatku nic nemění.
- **Účtenka u dluhu (fáze 6):** k položce dluhu lze nahrát fotku účtenky, vybrat řádky, které osoba dluží,
  a zapsat je jako rozpis. Detail ukazuje fotku se zvýrazněnými vybranými řádky a vedle nich jejich text.
- **Historie:** časová osa celkově, pro osobu i pro jednotlivou položku. Ukládají se i úpravy a mazání.

## 4. Poznámky s výpočty
- Každý řádek: `promenna = výraz`, výsledek se zobrazí vpravo.
- Komentář: `#` až do konce řádku.
- Více přiřazení na jednom řádku oddělených `;` (např. `a = 5; b = a * 2`).
- Desetinný oddělovač nastavitelný v Nastavení (čárka/tečka), výchozí podle jazyka telefonu.
- Měny: `vydaj = 125 Kč`, převod `vydaj_jpy = vydaj JPY` (alias `in JPY`, `->`).
- Číslo bez měny sečtené s částkou v měně se bere ve výchozí měně (v poli pro částku v měně účtu):
  `250 + 1 EUR` = 250 Kč + 1 EUR.
- **Odkazy na záznamy přes ID:** každý účet, pohyb, plánovaný pohyb i osoba má krátké ID (alias),
  které se samo navrhne z názvu, dá se změnit a je unikátní. Použití: `@fio` (zůstatek účtu),
  `@najem` (částka plánovaného pohybu), `@petr` (dluh osoby). Při přejmenování ID se odkazy
  v poznámkách automaticky přepíšou.
- **Kurzovní lístek ČNB:** uložený lokálně, tlačítko Sync, u výsledku je vidět datum kurzu.

## 5. Plánované pohyby (budoucí platby i příjmy)
Jeden mechanismus pro platby i příjmy, liší se znaménkem. Každý plánovaný pohyb má **povinně cílový účet**
(kam má platba přijít nebo odkud odejde).
- Příklady: výdaj 1. den v měsíci opakovaně (nájem), jednorázová platba k datu, příjem 8. 12. 2026
  500 Kč na účet X.
- Jednorázový (konkrétní datum).
- Záznam může mít **rozpis** (podpoložky s částkami, ze kterých se celková částka skládá).
- **Upozornění předem:** u každého záznamu počet dní předem pro notifikaci; výchozí počet je v Nastavení.
- Opakovaný: denně, týdně, měsíčně, ročně, vlastní interval; konec k datu, po N výskytech, nebo bez konce.
- **Rozmezí dní** (např. mezi 10. a 15. dnem v měsíci) = nejistý termín.
- **Částka vzorcem**, např. `pracovni_dny(1) * 1200` (pracovní dny minulého měsíce; `pracovni_dny()` = měsíc
  termínu, `pracovni_dny(n)` = n měsíců zpět). Výpočet zná víkendy a české svátky
  (včetně Velikonoc, offline).
- **Jen pracovní den** (zaškrtávátko): sobota → pátek, neděle → pondělí, přes svátky dál stejným směrem.
- **Výjimky:** zrušit konkrétní výskyt, posunout ho, změnit pro něj částku.
- **Potvrzení:** nepotvrzené výskyty září na dashboardu s tlačítkem „Přišlo“ / „Zaplaceno“.
  Potvrzení vytvoří skutečný pohyb s přesným datem a časem. Po termínu se výskyt značí jako zpožděný.

## 6. Kalendář
- U dne je projektovaný zůstatek = aktuální stav + plánované pohyby do toho dne, jen za účty
  s příznakem „v přehledu“ (filtr lze změnit).
- **Rozmezí:** výchozí je opatrný výpočet (nejistá platba se započte až posledním dnem rozmezí).
  Přepínač nahoře zapne zobrazení optimistické hodnoty v závorce. Barvení se pak řídí přepínačem.
- **Barvy:** gradient zelená → červená. V nastavení hranice pro součet i pro jednotlivé účty
  (např. pod 1 000 Kč červená, nad 20 000 Kč zelená, mezi tím plynule).
- Klepnutí na den → zůstatky po účtech + seznam pohybů toho dne.

## 7. Dashboard
- Roztahovací grid: widgety lze přetahovat a měnit jim velikost.
- Widgety:
  - koláč výdajů / příjmů podle kategorií
  - koláč rozložení majetku
  - celková částka
  - zůstatek jednoho účtu
  - poznámka s výpočty (jen hodnoty, obarvené podle účtu / kategorie)
  - nadcházející a nepotvrzené plánované pohyby (s tlačítkem potvrzení)
  - souhrn dluhů
  - malý kalendář

## 8. Pole pro částku (všude)
- Každé pole pro zadání částky má **kalkulačku**: lze psát výraz (`120 + 3 * 45`), převod měny
  (`50 EUR` → přepočet do měny účtu kurzem ČNB) a odkazy `@id`.
- Pod polem se průběžně ukazuje výsledek, uloží se výsledná částka (výraz se uloží k záznamu pro kontrolu).
- Stejný parser jako v poznámkách.

## 9. Ostatní
- **Záloha:** automaticky 1× denně, drží se posledních 5 záloh. Ruční export/import celé aplikace do JSON
  (hotovo ve fázi 3, Více → Export a import); CSV později.
- **Zámek aplikace:** biometrie / PIN zařízení.
- **Notifikace (nastavitelné):** nadcházející platba (počet dní předem u záznamu, výchozí v Nastavení),
  nepotvrzený očekávaný příjem,
  pokles projektovaného zůstatku pod hranici.
- **Widget na plochu** (Glance): celková částka a nejbližší platby.
- **Záruky** (22. 12. 2026): `TransactionItem.warrantyMonths` (DB 34), konec = datum pohybu + měsíce, takže se posune s datem.
  Nový sloupec se při aktualizaci doplní ze `sync_meta.base` (`SyncMeta.fillFromBase`): starší aplikace ho ze serveru uložila jen tam
  a bez doplnění by ho další úprava smazala všude. Stejně postupovat u dalších nových sloupců.
- **Widget „čeká na potvrzení“** (22. 12. 2026): platby z oznámení banky + termíny k potvrzení, ✓ zapíše. Oba widgety sledují data
  přímo v obsahu (`widgetChanges`), protože `update` během běžící relace Glance data znovu nenačte.
- **Automatické potvrzování oznámení** (22. 12. 2026): `NoticeConfig.auto` + `AccountRule.auto` (null = podle společného). Značka
  v `Transaction.source`: `notice:auto:<banka>` (`NoticeSource`). Když zapsat nejde (chybí kurz), zůstane návrh k potvrzení.
- **Rychlé zadání** (22. 12. 2026): dlaždice `QuickEntryTile` → okénko `QuickEntryActivity`; rozbor textu `QuickEntry` ve sdíleném modulu.
  Se zapnutým zámkem aplikace se okénko nejdřív ověří (výzva až po získání fokusu, dřív ji systém zruší).
- **Rozpočty** (hotovo 8. 12. 2026): měsíční limit u výdajové kategorie (včetně podkategorií), Více → Rozpočty
  (měsíce, pruhy, zbývá/přečerpáno, odhad tempa od 10. dne), dlaždice „Rozpočty“, upozornění při 80 % a 100 % (DB v16). Rozpočtový měsíc může začínat N. dnem (Nastavení → Rozpočty, např. 15 = výplata).
- **Import výpisu z banky** (8. 12. 2026): PDF Air Bank (pdfbox-android), Více → Import výpisu nebo ikona u účtu.
  Účet podle čísla účtu, kód transakce v `Transaction.externalId` (DB v17) → duplicity se přeskočí; párování s ručně
  zapsanými (stejná částka ±5 dní) a s plánovanými platbami; převody mezi vlastními účty podle čísla protiúčtu;
  kategorie se učí z předchozích pohybů (obchodník); kontrola počátečního/konečného zůstatku s opravou; úpravy řádků v importu.
  CSV libovolné banky: výběr sloupců (odhad podle záhlaví), formát, náhled s chybami, pak stejné párování.
- **Výhled zůstatku** (8. 12. 2026): dlaždice i obrazovka (Více → Výhled), 30 dní–rok, výběr účtů, s běžnou útratou
  (průměr 90 dní / zbytek rozpočtů), nejnižší bod, hranice v grafu, seznam plánovaných pohybů se zůstatkem;
  upozornění, když součet v přehledu do 30 dní klesne pod hranici.
- **Scénáře výhledu „co když“** (23. 12. 2026): `Scenario.kt` ve sdíleném modulu, karta ve výhledu (`ScenarioUi.kt`, web `ScenarioCard.svelte`).
  Změny: nový výdaj / příjem ve výchozí měně (jednorázově, týdně, měsíčně, ročně, s koncem) a vynechaný plán v období. Původní výhled
  zůstává v grafu čárkovaně, souhrn ukazuje rozdíl. Žije jen na obrazovce – nezapisuje se do dat ani nesynchronizuje, dlaždice a upozornění ho neznají.
- **Import a hromadný export faktur** (23. 12. 2026): sdílené `InvoiceImport` (parse → plan → build), `InvoiceExport` a malý parser `Xml`; Android `InvoiceTransferScreens.kt`
  + `InvoiceFiles.kt`, web `InvoiceImport.svelte`, `InvoiceExport.svelte`, `lib/zip.ts`. Import: Fakturoid XML (pole podle jejich API, na názvu `client-name`/`client_name` nezáleží),
  ISDOC (i ISDOCX a ZIP), Peppol UBL. Doklad je duplicitní podle dodavatele, druhu a čísla; odběratel se hledá podle IČ, DIČ, pak názvu; cizí dodavatel a doklad k platbě se nepřevede.
  Součet se vždy porovná se souborem: rozdíl do 1 jednotky měny dorovná položka „Zaokrouhlení“ (do DPH se nepočítá), větší je „Ke kontrole“. Export: PDF (Android spojí přes
  PDFBox, web tiskne), PDF v ZIPu (jen Android), XLSX, CSV, ISDOC v ZIPu, Pohoda XML (version_2, ověřeno proti XSD). Koncepty nikdy, stornované ne do ISDOC a Pohody.
- **Přijaté doklady a odpočet DPH** (23. 12. 2026): tabulka `received_docs` (DB 39), logika `ReceivedDocs` ve sdíleném modulu, obrazovky `ReceivedDocScreens.kt`, web
  `ReceivedDocs.svelte`. Částky vždy v Kč podle sazeb 21 / 12 / bez daně. Druh: běžný (B.2 nad 10 000 Kč s českým DIČ, jinak B.3), přenesená daň (B.1), z EU a ciziny (A.2),
  bez odpočtu. Období DPH podle `claimDate`, jinak DUZP; výdaj podle dne úhrady, u plátce bez DPH. `transactionId` = platba, ta se do výdajů podruhé nepočítá.
  `percent` krátí odpočet i výdaj. Import přes `InvoiceImport.parse`. `vatCode` (DB 40) = předmět plnění u přenesené daně, u ciziny Z zboží z EU, D dovoz, prázdné služba. Neumí krácený odpočet (koeficient).
- **Termíny pro podání** (24. 12. 2026): `TaxDeadlines` ve sdíleném modulu, karta `TaxDeadlinesCard.kt` / `TaxDeadlines.svelte` nad dlaždicemi přehledu s nejvíc dlaždicemi faktur (když žádné nejsou, prvního)
  a v Přiznání a pojištění. Elektronické podání: přiznání 1. 5., ČSSZ 1. 6., pojišťovna měsíc po posunutém termínu přiznání, vždy na nejbližší pracovní den. Jiné datum = `deadlines` v pravidlech roku.
  Ukazuje se od 1. 1., dokud není všechno podané nebo skryté; stav je v `taxData` („2026.podano.dpf“, „2026.terminySkryt“). Termín přes daňového poradce neřeší.
- **Daňové roky ze serveru** (24. 12. 2026): výpočet i soubory XML řídí pravidla roku `TaxYear`; co v nich chybí, bere se ze zabudovaných `TaxRules` (2026). Vzorce `TaxFormula`, šablony
  `TaxTemplate` (`{vzorec}`, `{!vzorec}`, `pokud`, `pro`), výběr roku `TaxYears`, náhled a kontrola pro editor `TaxPreview`. Server: `GET /v1/tax-years` (přihlášení, jen zveřejněné),
  `GET/PUT/DELETE /v1/admin/tax-years[/{rok}]` (`publish: false` = jen rozepsané), uložené v `server_settings` jako `taxYear.<rok>`, stejně v Pythonu i PHP. Editor `TaxYears.svelte`
  (údaje jdou přetáhnout, porovnání se schématem XSD v `taxSchema.ts`), web je drží v localStorage, aplikace v `tax_years.json` (`TaxYearsStore`). Bez serveru platí jen zabudovaný rok 2026.
  Aktualizaci aplikace pořád potřebuje změna sazeb DPH 21 a 12 % (jsou ve sloupcích dokladů) a údaj, který aplikace nezná a nejde doplnit vlastním polem.
- **Soubory XML pro DPH** (24. 12. 2026): `VatReturn` ve sdíleném modulu, DPHDP3 a DPHKH1 (verze 03.01) z čísel `TaxReport`, jméno a úřad z `taxData`; zobrazení pod DPH v `TaxScreen.kt`
  a `Taxes.svelte` (`TaxFields`, `TaxFile`). U faktury s 0 % vybírá uživatel řádek přiznání, uloží se do `taxData` jako „RRRR.dph.číslo“ a „RRRR.dphkod.číslo“. Jen řádná podání fyzické osoby
  (plátce, identifikovaná osoba bez kontrolního hlášení). Ř. 40–44 krátí `percent`. Osvobozené plnění bez nároku soubor zablokuje. Číselníky: `https://adisspr.mfcr.cz/dpr/epo_ciselnik?C=k_pred_pl`.
- **Zdravotní pojišťovna** (24. 12. 2026): `TaxReturn.healthSection()`, rok 2026: 13,5 % z vyššího z poloviny zisku a poloviny průměrné mzdy krát měsíce s minimem. Společné XML pojišťovny nemají,
  proto jen textový podklad. Bez povinného minima je nová záloha 0 (změna od 1. 1. 2026).
- **Přiznání k dani a přehled pro ČSSZ** (23. 12. 2026): `TaxReturn` ve sdíleném modulu (formulář, výpočet, kontroly i oba soubory XML), úřady v `TaxOffices`,
  obrazovka `TaxReturnScreen.kt`, web `TaxReturn.svelte` (oba jen vykreslí `form()`). Vyplněné údaje jsou v `InvoiceSupplier.taxData` (JSON, DB 38), roční klíče mají
  předponu roku („2026.dary“). Zabudované sazby, limity a formáty jsou pro rok 2026, další roky viz Daňové roky: DPFDP7 01.01 z EPO a OSVC2026 z ČSSZ. EPO zatím bere jen roky 2024 a 2025.
  Popis DPFDP7 v PDF číst přes `pdftotext -table`, běžný režim prohazuje čísla řádků.
- **Daně a DPH** (23. 12. 2026): `TaxReport` ve sdíleném modulu, obrazovka `TaxScreen.kt`, web `Taxes.svelte`; nastavení u dodavatele `taxExpenses`
  (80/60/40/30 = paušál, 0 = skutečné, -1 = paušální daň), `vatMonths` (1/3), `taxTag` (DB 37). Příjem = uhrazené faktury bez DPH podle data úhrady + příjmy
  se štítkem, které nejsou úhradou faktury; dobropis jen k uhrazené faktuře; zálohové faktury ne. Paušál nejvýš z 2 mil. Kč. DPH podle DUZP v Kč kurzem faktury;
  A.4 = český DIČ a doklad nad 10 000 Kč včetně daně, jinak A.5; sazba 0 % zvlášť. Odpočet viz přijaté doklady, daň a pojistné viz přiznání.
- **Výlety a projekty** (22. 12. 2026): tabulka `trips` (DB 35), pohyby se přiřazují jen štítkem (`tag`), rozpočet a termín nepovinné; příjmy se štítkem
  útratu snižují, převody se nepočítají, měny podle dnešního kurzu ČNB. `autoTag`: nový výdaj v termínu (editor, rychlé zadání, oznámení banky)
  dostane štítek sám, potvrzení plánu a import výpisu ne.
- **Skutečný kurz plateb v cizí měně** (23. 12. 2026): `Transaction.foreignAmount` + `foreignCurrency` (původní částka) a `foreignEstimate` (Kč jsou jen odhad podle ČNB).
  `amount` je dál v měně účtu, zůstatky a rozpočty se nemění; kurz se neukládá, počítá ho sdílený `ForeignPay` proti ČNB ze dne platby. Odhad: částka zadaná
  v cizí měně, potvrzení plánu, oznámení banky. Skutečná: přepsaná částka v měně účtu, „Doplnit skutečnou částku“, import výpisu (najde odhad podle stejné cizí
  částky, u CSV podle názvu a částky do 8 %, a opraví ho). Převod mezi měnami jen porovná obě částky. Součet je v detailu plánu a výletu; odhady se do něj nepočítají.
- **Sloupce přidané aktualizací a sync:** `SyncAccount.syncedColumns` + `SyncEngine.fillNewColumns` – telefon aktualizovaný později si hodnoty nových sloupců doplní
  ze základu záznamu, jinak by je první úprava všude smazala. Platí samo pro každý další sloupec.
- **Měna cílové země a dlaždice výletu** (22. 12. 2026): `Trip.localCurrency` + nepovinný `localRate` (kolik měny rozpočtu stojí 1 jednotka místní měny; prázdné = ČNB). Vlastní kurz
  platí pro převod mezi oběma měnami, ostatní měny jdou podle ČNB. Texty i čísla dlaždic počítá sdílený `TripTiles` (telefon `TripTile.kt`, web `TripTile.svelte`). Typy `TRIP_*`,
  nastavení `tripId` (bez něj první výlet v pořadí) a `currency` u kurzu. Denní částka = zbytek na začátku dneška / zbývající dny. „Vytvořit přehled“ u výletu založí záložku s dlaždicemi
  (`TripTiles.board`). Verze 1.21 a starší neznámý typ dlaždice neotevře: nejdřív aktualizovat všechny telefony, pak dlaždice přidávat.
- **Rozpočet výletu z více měn** (31. 12. 2026, DB 44): `Trip.budgetExtra` = JSON pole `TripMoney` (částka, měna, popisek), `budget` zůstává hlavní část. `TripProgress.budget` je součet v měně výletu, `purses` zbytek po měnách
  (platby podle měny účtu, směna = převod se štítkem výletu). Verze 1.31 a starší vidí jen hlavní část.
- **Widget výletu na plochu** (31. 12. 2026, `TripWidget`): hlavička v barvě výletu (zbývá, pruh, utraceno), pod ní dnešek a částka na den, zbytek po měnách, graf dnů s limitem
  a poslední výdaje – oddíly podle výšky. Sám ukazuje probíhající výlet, › přepne další (stav Glance), + otevře výdaj se štítkem výletu (`Routes.txEdit(trip = )`).
- **Dluhy výletu a vyúčtování** (23. 12. 2026): `TripDebts.kt`, bez změny databáze. K výletu patří dluhy s jeho štítkem, dluhy z rozdělených účtenek
  označených pohybů (`source` = `items:<alias>`), splátky k nim přiřazené a nepřiřazené splátky se štítkem. Dluh označený jako zaplacený se bere jako vrácený.
  Rozpočet počítá celý výdaj, pod ním je „Z toho ti vrátí X, tvoje útrata Y“. Vyúčtování (`TripSettlement`) obsahuje jen dluhy jednoho člověka
  z toho výletu, poznámky jen na přání; QR platba je na částku, kterou dluží on (co dlužím já, se neodečítá a je v dokumentu zvlášť).
  Export dluhů má filtr Výlet, dlaždice `TRIP_DEBTS`. Úprava dluhu z účtenky v telefonu zachovává `source`.
- **Spořicí cíle** (8. 12. 2026): tabulka `goals` (DB v18), naspořeno = zůstatek účtu nebo ručně (Přidat / ubrat), volitelný termín;
  potřebná měsíční částka, tempo (účet: 90 dní, ručně: od založení), odhad splnění, stav stíhá/nestíhá; dlaždice, záloha, upozornění na splnění; z cíle jde rovnou založit účet (obálku), cíl se ukazuje v detailu účtu.
- **Opakované platby z historie** (8. 12. 2026): `Recurring.detect` seskupí pohyby bez plánu (účet, druh, první 2 slova názvu),
  pozná týden / 2 týdny / měsíc / 2, 3, 6 měsíců / rok; vynechá pokryté plány, skončené a skryté. Více → Najít opakované platby
  a pruh v seznamu plánů; „Vytvořit plán“ založí plán od dalšího termínu a staré pohyby k němu přiřadí (plannedId).
- **Měsíční přehled** (8. 12. 2026): `MonthlyReport.render` = samostatné HTML (bez JS, tmavý režim): souhrn proti min. měsíci a průměru,
  zůstatky účtů, výdaje/příjmy podle hlavních kategorií, útrata po dnech (SVG), rozpočty, top 10 výdajů, cíle, plán na další měsíc.
  Období podle začátku rozpočtového měsíce. Více → Měsíční přehled: náhled (WebView), uložit, sdílet, otevřít v prohlížeči.
- **Ceny z účtenek** (8. 12. 2026): `Prices` – hledání položek výdajů (bez diakritiky, začátky slov), výrobky podle normalizovaného
  názvu, obchod = první slovo názvu pohybu. Více → Ceny z účtenek: nejčastěji kupované, detail s grafem ceny, srovnáním obchodů a nákupy;
  „Srovnat vše pro dotaz“ spojí různé názvy. Cena za jednotku (ks, kg, l), když je u položky množství.
- **Kolik můžu dnes utratit** (24. 12. 2026): `DailyLimit` – (zůstatky − plánované výdaje do výplaty − rezerva + co dnes padlo mimo plány) / dny do výplaty, minus dnešek.
  Výplata = nejbližší plánovaný příjem do 62 dní, který má aspoň polovinu největšího; bez něj konec měsíce. Příjmy se nepočítají, účty spořicích cílů se vynechají
  (kromě ručně vybraných). Nastavení `dailyAccounts`, `dailyReserve` se synchronizují. Dlaždice `DAILY`, widget `DailyWidget`.
- **Nákupní kalkulačka** (31. 12. 2026, jen telefon): `Shopping`, `ShoppingCart`, `ShoppingData`. Pořadí: cena × množství (kusy, nebo g/ml podle ceny za kg, 100 g či litr)
  → sleva na položku → sleva na nákup (rozpočte se poměrně) → DPH a podíly (nejdřív přesné částky a procenta, zbytek podle dílů) → poukazy. Poukaz je v pohybu
  záporný řádek a odečte se z `Voucher.remaining`. Seznam, limit a poslední ceny zboží drží `ShoppingStore` (jen v zařízení a v záloze pod klíčem `shopping`).
- **Sazby DPH**: výchozí `VatCountries`, úpravy `VatEdits` v nastavení `vatRates` (synchronizuje se). Načtení z github.com/ibericode/vat-rates (MIT) jen na klepnutí, rozdíly se před použitím ukážou. Samostatná položka v menu aplikace (Více) i webu (`/dph`, `VatRates.svelte`).
- **Nákup na webu** (`/nakup`, `/nakup/seznam`, `/nakup/hotovo`): kalkulačka i seznam. Počítá `ShoppingCalc` (JS export nad `Shopping`, `ShoppingCart`, `ShoppingData`), stav drží `lib/shop.svelte.ts` šifrovaně jen v prohlížeči (`Vault.saveLocal`), s telefonem se synchronizuje jen seznam. Účet, lidé a poukazy jsou ve stavu podle uid.
- **Ceník** (`/cenik`, 31. 12. 2026, DB 43): tabulka `price_items` (`PriceItem`), na webu `PriceList.svelte`, v telefonu `PriceListScreens.kt` (`pricelist`, `pricelist/edit/{id}`). Rychlá faktura = výběr zboží + odběratel; `PriceList.rows` zvolí způsob cen na faktuře podle ceníku, aby se ceny nezaokrouhlovaly dvakrát. V editoru faktury je výběr „Z ceníku“.
- **Nákup a platba z banky** (`BankNotices.matchTransaction` / `matchRecorded`): oznámení se propojí s už zapsaným pohybem na stejném účtu do 12 hodin, místo aby vznikl druhý. U odhadu podle ČNB smí být částka o 8 % jiná: `amount` se přepíše na skutečně strženou, částka z obchodu zůstane ve `foreignAmount` („Zaplaceno v cizí měně“) a položky i dluhy se přepočítají (`ForeignPay.rescale`). Když byla banka rychlejší, propojení nabídne přehled nákupu (do 2 hodin). „Vrátit“ nákup nemaže, jen ho odpojí (`LinkedBefore`).
- **Půjčky, energie, poukazy** (24. 12. 2026, DB 41): tabulky `loans` + `loan_events`, `meters` + `meter_readings`, `vouchers` (`EvidenceDao`), výpočty `Loans`, `Meters`, `Vouchers`, `Barcodes`.
  Půjčka: anuita se splátkou v den v měsíci, úrok za měsíc (1/12 roční sazby), události = mimořádná splátka, nová sazba, nová splátka; zbytek se vždy dopočítá. Do majetku přes `NetWorth`.
  Měřič: období rok od `periodStart`, odhad rovnoměrně, nebo podle loňska, když jsou odečty; pokles stavu = nový měřič. Poukaz: hodnota nepovinná, upozornění 14 a 3 dny předem.
  Kódy: Code 128 a EAN kreslí `Barcodes` (telefon i web), ostatní druhy jen telefon (ZXing, `CardCodes`); každý kód se před zobrazením přečte zpět.
  Verze 1.28 a starší neznámé dlaždice `DAILY` a `VOUCHERS` neotevřou: nejdřív aktualizovat telefony, pak dlaždice přidávat.
- **Výběr barvy a ikony** (24. 12. 2026, DB 42 `Voucher.icon`): `ColorPicker` / `ColorPick.svelte` = 7 barev (`Palette.quick`, `QUICK_COLORS`) a míchátko (odstín, sytost, jas, kód); platí i pro barvu faktur, barva motivu aplikace zůstává.
  Web má ikony z `IconCatalog` ve vygenerovaném `iconCatalog.ts`; po změně katalogu `WEB_ICONS=write` a test `WebIconsTest`, který shodu hlídá.
- **Osobní inflace** (24. 12. 2026): `Inflation` – výrobky (název + jednotka) koupené v obou obdobích, obvyklá cena = medián, váha = útrata
  v novějším období; skok ceny přes trojnásobek se vynechá. Období: posledních 12 měsíců, nebo uzavřený rok. Inflace ČSÚ z otevřených dat
  (CEN0101ET01, CEN0101ET05), aplikace i prohlížeč je stahují přímo nejvýš jednou denně; ukazuje se jen u korun.
- **Množství u položek a sjednocení názvů** (8. 12. 2026): `TransactionItem.quantity/unit` (DB v19), parser účtenek bere množství
  z řádků „2 ks x 11,90“ / „0,931 kg * 84,90“, editor má pole Množství. Při čtení účtenky `ItemNameMatcher` přejmenuje položky
  na už zapsané (naučené přejmenování → stejný název bez diakritiky/velikosti → podobný název se stejnými čísly, Levenshtein ≥ 0,8);
  ruční přejmenování ve skeneru se uloží (`ItemAliases`, SharedPreferences) a příště se použije samo.

## Stav (3. 12. 2026)
Hotové fáze 1–7. Dashboard: živá úprava (úchyt pro přesun, kulička pro velikost), koláče i sloupce,
dlaždice „Po měsících“ a „Poznámka s čísly“. Skener účtenek: ML Kit v telefonu, fotka/galerie/nedávné,
ruční výběr obchodu a celkové částky, zvětšení a sdílení fotky. Export/import jako ZIP (data.json + receipts/).
Plánované platby jde pozastavit (od–do nebo do odvolání). Denní automatická záloha (posledních 5 ZIPů,
složka aplikace nebo vybraná složka), zámek aplikace (otisk / zámek telefonu, po 30 s v pozadí),
widget na plochu (součet + nejbližší plánované). Historie ceny plánů (nová cena platí od data, graf),
tmavý/světlý režim v Nastavení, vlastní paleta nebo barvy z tapety, nový vzhled dashboardu.
Účty: řazení (vlastní pořadí s přetahováním, název, zůstatek) a seskupení (typ, vlastní skupina, banka, měna), sbalitelné skupiny se součtem.
Účtenky (5. 12. 2026): víceřádkové položky (množství pod názvem – Kaufland, nad názvem – Penny), „Součet“, odolnost
vůči chybám OCR (mezera za čárkou, „29 90 F“, kusy sousedních řádků); před čtením otočení a ořez (návrh ořezu podle
textu); PDF účtenky (stránky se vykreslí do obrázku, PDF se přiloží k pohybu); čárový/QR kód z účtenky se uloží
a zobrazí nad ní, klepnutím přes celou obrazovku; přečtené řádky a úpravy se ukládají vedle fotky (`<fotka>.json`)
a při dalším otevření téže účtenky se načtou („Přečíst znovu“ je zahodí). Přílohy u pohybu (PDF, obrázky; DB v12).
Poznámky: přepínač kurzu ČNB o 1–30 dní zpět. Dashboard: dlaždice „Nejbližší platba“, Zpět v úpravách jen ukončí úpravy.

## Pořadí vývoje
1. Kostra projektu, parser výrazů + kurzy ČNB, pole pro částku s kalkulačkou, účty a typy účtů,
   pohyby, kategorie
2. Lidé a dluhy s historií
3. Plánované pohyby, potvrzování, kalendář s barvami
4. Poznámky s výpočty, kurzy ČNB
5. Dashboard (grid)
6. Skener účtenek
7. Záloha, zámek, notifikace, widget na plochu

## Další plán (8. 12. 2026)
1. ~~Rozpočty podle kategorií~~ hotovo
2. ~~Import výpisu z banky (Air Bank PDF)~~ hotovo
3. ~~Výhled zůstatku~~ hotovo
4. ~~Spořicí cíle~~ hotovo
5. ~~Opakované platby z historie~~ hotovo
6. ~~Měsíční přehled (HTML)~~ hotovo
7. ~~Ceny z účtenek~~ hotovo
8. ~~Plánované převody~~ hotovo – druh plánu „Převod“ (z účtu → na účet, stejná měna, DB v20). Plán může mít „Termíny: po <plán>“ + N dní: řídí se výskyty výplaty (pracovní dny, ruční posun, vynechání). Detail příjmu: „Rozdělení – co z toho jde dál“, kolik zůstane, tlačítko „Přidat převod po výplatě“. Výhled/kalendář/widget/přehled počítají převod jako −/+ na účtech, převod uvnitř zvoleného rozsahu = 0. Potvrzení zapíše pohyb typu převod.
9. ~~Graf toku peněz~~ hotovo – Více → „Tok peněz“ (Sankey, měsíc rozpočtu, účty v přehledu, měna přehledu). Režim „Kategorie“: příjmy → Příjmy → výdaje + Uspořeno/Z úspor. Režim „Přes účty“: příjmy → účet, kam přišly → (převody) → účet, ze kterého se platilo → výdaje + Zůstalo; co účet utratil navíc, přitéká „Z úspor“. Klepnutí na uzel zvýrazní jeho toky a vypíše odkud/kam. Výpočet a rozložení data/MoneyFlow.kt (sdílí obrazovka i HTML), test MoneyFlowTest. Měsíční HTML přehled má kartu „Tok peněz“ (SVG, režim přes účty).
