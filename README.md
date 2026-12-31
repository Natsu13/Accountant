# Accountant

Osobní účetnictví pro Android a web. Účty, pohyby, plánované platby a příjmy, rozpočty, výhled zůstatku
a import výpisů z banky. Všechno běží v telefonu. Volitelně jde data synchronizovat přes vlastní server
mezi telefony a webem, a to šifrovaně (end-to-end): server obsah nikdy nevidí.

<p>
  <img src="docs/screenshots/home.png" width="240" alt="Přehled">
  <img src="docs/screenshots/movements.png" width="240" alt="Pohyby">
  <img src="docs/screenshots/calendar.png" width="240" alt="Kalendář">
</p>

## Co umí

- **Účty a pohyby** – výdaje, příjmy, převody mezi účty, opravy zůstatku, kategorie s podkategoriemi, štítky,
  rozpis na položky, více měn s kurzy ČNB. Částka jde psát i jako výpočet (`120 + 3 * 45`, `50 EUR`, `@ucet`).
- **Skener účtenek** – přečte položky z fotky (ML Kit v telefonu) i s množstvím (`0,931 kg × 84,90`)
  a sjednotí názvy s tím, co už je zapsané.
- **Plánované pohyby** – platby, příjmy a převody; opakování, rozmezí („přijde 10.–15.“), jen pracovní dny,
  vzorce (`pracovni_dny(1) * 1200`), pozastavení, výjimky, historie ceny, automatické potvrzení, připomínky.
- **Rozdělení výplaty** – převody navázané na výplatu („den po výplatě 5 000 Kč na obálku“); posunou se s ní.
- **Kalendář** – zůstatek pro každý den dopředu, svátky, plánované pohyby.
- **Výhled zůstatku** – 30 dní až rok, s běžnou útratou nebo podle rozpočtů, nejnižší bod, upozornění pod hranicí.
  Scénáře „co když“: zkus novou platbu nebo výpadek příjmu, nic se nezapíše.
- **Rozpočty** – měsíční limity kategorií, upozornění na 80 % a 100 %.
- **Spořicí cíle** – kolik měsíčně, kdy to bude, napojení na spořicí účet (obálku).
- **Výlety a projekty** – rozpočet na dovolenou nebo rekonstrukci v libovolné měně i složený z víc měn (účet + hotovost), kolik zbývá na den a za co to bylo. Částky i v měně cílové země a vlastní přehled s dlaždicemi (dnešní částka, kurz, rychlý převod). Kdo ti za výlet dluží a vyúčtování jen za něj k odeslání (PDF s QR platbou).
- **Skutečný kurz** – u platby v cizí měně vidíš kurz banky, kurz ČNB a kolik tě přepočet stál; součet i u předplatného a výletu.
- **Import a export faktur** – převod z Fakturoidu (XML), ISDOC a Peppol UBL; hromadný export za období do PDF, Excelu, CSV, ISDOC a Pohody.
- **Daně a DPH** – podklad pro přiznání z faktur: příjmy, výdaje paušálem nebo skutečné, obrat k limitu, DPH na výstupu, odpočet a rozpis pro kontrolní hlášení.
- **Přijaté doklady** – faktury a účtenky za podnikání, ručně nebo z ISDOC a Peppol UBL, spárování s platbou; počítá se z nich odpočet DPH a skutečné výdaje.
- **Přiznání k dani a pojištění** – z faktur a krátkého formuláře spočítá daň z příjmů, důchodové a zdravotní pojištění. Uloží soubory XML pro finanční úřad (EPO) a ČSSZ a podklad k opsání pro zdravotní pojišťovnu. Nic neodesílá.
- **Termíny pro podání** – od nového roku ukáže přehled fakturace, kolik dní zbývá na přiznání a přehledy pro ČSSZ a zdravotní pojišťovnu; jde označit jako podané nebo skrýt.
- **Daňové roky** – správce serveru upraví na webu (Správa serveru → Daně) částky, vzorce i šablony XML pro každý rok; aplikace a web si je stáhnou bez aktualizace.
- **Soubory pro DPH** – přiznání k DPH a kontrolní hlášení v XML pro EPO za měsíc nebo čtvrtletí.
- **Import výpisu** – PDF Air Bank a CSV libovolné banky; párování s ručně zapsanými a plánovanými pohyby,
  převody mezi vlastními účty, kontrola zůstatku, učení kategorií.
- **Opakované platby z historie** – najde pravidelné pohyby bez plánu a jedním klepnutím z nich udělá plán.
- **Ceny z účtenek** – hledání položky, vývoj ceny, srovnání obchodů, cena za kg / l / kus.
- **Kolik můžu dnes utratit** – jedno číslo na den do výplaty po plánovaných platbách a rezervě; i jako dlaždice a widget na plochu.
- **Půjčky a hypotéka** – zbývající dluh, úroky, konec fixace a co udělá mimořádná splátka; dluh se odečte ve vývoji majetku.
- **Energie a zálohy** – odečty elektřiny, plynu, vody a tepla, odhad přeplatku nebo nedoplatku a zálohy, aby to vyšlo.
- **Nákupní kalkulačka** – sčítání nákupu v obchodě: kolik zbude na účtu, DPH podle země, cizí měny, slevy na položku i celý nákup, platba poukazem, váha, nákupní seznam, limit, doplnění známého zboží podle kódu, dělení mezi lidi (díly, procenta, přesná částka) s dluhy a QR platbou; po dokončení se zapíše i s položkami a spojí se s platbou z banky, i když banka počítala jiným kurzem. Kalkulačka, nákupní seznam a sazby DPH jsou v telefonu i na webu.
- **Ceník a rychlá faktura** – zboží a služby s cenou, ze kterých se fakturu složí pár klepnutími.
- **Poukazy a karty** – dárkové poukazy a věrnostní karty s kódem pro pokladnu, zůstatkem a upozorněním na konec platnosti.
- **Osobní inflace** – o kolik zdražil tvůj vlastní nákup proti loňsku a srovnání s inflací ČSÚ.
- **Tok peněz** – Sankey graf: odkud peníze přišly, přes které účty a kam odešly; přiblížení dvěma prsty.
- **Měsíční přehled** – samostatná HTML stránka (uložit, sdílet, otevřít v prohlížeči).
- **Rychlé zadání** – dlaždice v rychlém nastavení telefonu: napíšeš „oběd 150“ a zapíše se výdaj i s kategorií.
- **Další** – lidé a dluhy, poznámky s výpočty, QR platby, widgety na plochu (zůstatek, čeká na potvrzení, dnes můžeš utratit, výlet), záruky věcí z účtenek, rychlé akce, zámek, denní záloha, export/import JSON.

## Obrazovky

| Plánované pohyby | Rozdělení výplaty | Výhled zůstatku |
|---|---|---|
| <img src="docs/screenshots/planned.png" width="240"> | <img src="docs/screenshots/salary.png" width="240"> | <img src="docs/screenshots/forecast.png" width="240"> |

| Tok peněz | Spořicí cíle | Ceny z účtenek |
|---|---|---|
| <img src="docs/screenshots/flow.png" width="240"> | <img src="docs/screenshots/goals.png" width="240"> | <img src="docs/screenshots/prices.png" width="240"> |

| Měsíční přehled |
|---|
| <img src="docs/screenshots/report.png" width="240"> |

Snímky jsou z emulátoru s testovacími daty.

## Zprovoznění a používání

Aplikace funguje sama, bez účtu a bez internetu. Synchronizaci si můžeš zapnout kdykoli později.

### 1. Aplikace

1. Stáhni `Accountant-<verze>.apk` z [Releases](../../releases) a v telefonu ho otevři (Android 8+, instalaci z neznámého zdroje je potřeba povolit).
2. Založ si účty (hotovost, banka, spoření) s dnešním zůstatkem.
3. Zapisuj pohyby ručně, vyfoť účtenku, nebo naimportuj výpis z banky.
4. Do **Plánů** dej nájem, předplatné a výplatu. Kalendář a výhled zůstatku pak ukážou, jak vyjdeš.

Novější verzi nainstaluj přes tu stávající, data zůstanou.

### 2. Synchronizace a web

Synchronizace je volitelná a šifrovaná: data se zašifrují v zařízení a server je nepřečte.

1. V aplikaci otevři **Více → Synchronizace** a vyber server: oficiální `https://accountant.natsu.cz`, nebo **Vlastní server** a jeho adresu.
2. Zvol **Nový účet**, zadej e-mail a heslo.
3. Ulož si **klíč pro obnovení**. Bez hesla i bez klíče data nikdo neobnoví, ani správce serveru.
4. Na dalším telefonu zvol **Přihlásit**. Data v něm se spojí s daty na serveru.
5. V počítači otevři adresu serveru (např. <https://accountant.natsu.cz>) a přihlas se stejným e-mailem a heslem.

Účet se zakládá v aplikaci, na webu se jen přihlašuje. Web umí skoro totéž co aplikace, kromě skenování účtenek fotoaparátem.

### 3. Vlastní server

| Kde | Co použít | Návod |
|---|---|---|
| Běžný webhosting s PHP 8.1+ | [`server-php/`](server-php/) + web, nahrává se přes FTP | [server-php/README.md](server-php/README.md) |
| VPS, NAS, Raspberry Pi | [`server/`](server/) (Python nebo Docker) | [server/README.md](server/README.md) |

Oba servery mají stejné API i data, jde mezi nimi přejít zkopírováním složky `data/`. Na internetu je nutné HTTPS.

**PHP hosting:** sestav web (viz [Sestavení](#sestavení)), obsah `webapp/dist/` zkopíruj do `server-php/public/`, z `config.example.php`
udělej `config.php` a vše nahraj na hosting.

**Docker:**

```bash
git clone https://github.com/Natsu13/Accountant.git
cd Accountant/server
# v Caddyfile nastav svou doménu, v docker-compose.yml režim single / multi
docker compose up -d
```

Že server běží, poznáš na `https://tvoje-domena/.well-known/accountant`. První založený účet je **správce serveru**.

### 4. Správa a aktualizace serveru

Správce má na webu **Nastavení → Správa serveru**: místo na disku, uživatele a kvóty, registraci a pozvánky, oznámení a log přihlášení.

Od verze 1.17 se tam server i web aktualizují přetažením podepsaného zipu: v přehledu **Aktualizace → Nová verze** → přetáhnout zip →
potvrdit heslem. Data ani nastavení se nezmění a předchozí verze jde vrátit tlačítkem **Vrátit**. Balíky dělá
[`scripts/pack_server.py`](scripts/pack_server.py):

```sh
python scripts/pack_server.py --build    # → build/deploy/accountant-server-web-<verze>.zip a …-python-<verze>.zip
python scripts/pack_server.py deploy     # nahraje balík na server (token ze Správy serveru, od verze 1.18)
```

Server přijme jen balíky podepsané klíčem, kterému věří. S vlastním serverem si klíče vytvoříš příkazem
`python scripts/pack_server.py keygen` a veřejné části vložíš do kódu serveru (kam, příkaz vypíše).

## Sestavení

Kotlin, Jetpack Compose (Material 3), Room, WorkManager, Glance, CameraX + ML Kit. Min. Android 8 (API 26).

```sh
./gradlew assembleDebug testDebugUnitTest
```

Web a server:

```sh
./gradlew :shared:jsBrowserProductionLibraryDistribution    # sdílená logika pro web
cd webapp && npm ci && npm test && npm run build
cd ../server && pip install -e .[dev] && pytest
```

Podpis release klíčem: na počítači z `local.properties` (není v gitu):

```properties
signing.storeFile=C:/cesta/ke/klici.jks
signing.storePassword=…
signing.keyAlias=…
signing.keyPassword=…
```

Bez nich se podepisuje běžným debug klíčem. Se stejným klíčem jdou buildy z Android Studia instalovat přes vydanou verzi a naopak.

## Vydání

```sh
git tag v1.1 && git push origin v1.1
```

GitHub Actions sestaví podepsané APK (verze z tagu, `versionCode` 1.1 → 10100) a přiloží ho k release.
Klíč je v secrets repozitáře: `SIGNING_KEYSTORE_BASE64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`.

Podrobný popis funkcí a stav vývoje: [docs/SPEC.md](docs/SPEC.md).
