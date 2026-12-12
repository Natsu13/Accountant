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
- **Rozpočty** – měsíční limity kategorií, upozornění na 80 % a 100 %.
- **Spořicí cíle** – kolik měsíčně, kdy to bude, napojení na spořicí účet (obálku).
- **Import výpisu** – PDF Air Bank a CSV libovolné banky; párování s ručně zapsanými a plánovanými pohyby,
  převody mezi vlastními účty, kontrola zůstatku, učení kategorií.
- **Opakované platby z historie** – najde pravidelné pohyby bez plánu a jedním klepnutím z nich udělá plán.
- **Ceny z účtenek** – hledání položky, vývoj ceny, srovnání obchodů, cena za kg / l / kus.
- **Tok peněz** – Sankey graf: odkud peníze přišly, přes které účty a kam odešly; přiblížení dvěma prsty.
- **Měsíční přehled** – samostatná HTML stránka (uložit, sdílet, otevřít v prohlížeči).
- **Další** – lidé a dluhy, poznámky s výpočty, QR platby, widget na plochu, rychlé akce, zámek, denní záloha, export/import JSON.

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

## Synchronizace a webová verze

Synchronizace je volitelná a potřebuje vlastní server: [`server/`](server/) (Python, jde i přes Docker),
nebo [`server-php/`](server-php/) pro běžný PHP webhosting (stejné API i data).
Nejrychlejší cesta na serveru s doménou a Dockerem:

```bash
git clone https://github.com/Natsu13/Accountant.git
cd Accountant/server
# v Caddyfile nastav svou doménu, v docker-compose.yml režim single / multi
docker compose up -d
```

Nejjednodušší je **oficiální server** `https://accountant.natsu.cz` (v aplikaci **Více → Synchronizace**, je první v nabídce; web je na stejné adrese).
S vlastním serverem: **Více → Synchronizace → Vlastní server** → `https://tvoje-domena` → **Nový účet**.
Ulož si **klíč pro obnovení**: bez hesla i bez klíče data obnovit nejde. První účet je správce serveru.

Webová verze (`webapp/`, Svelte) umí skoro totéž co aplikace (kromě skenování účtenek fotoaparátem) a běží na stejné adrese jako server.
Celý návod (zkouška v domácí síti, HTTPS, web, služba systemd, konfigurace, zálohy):
[`server/README.md`](server/README.md).

## Instalace

APK je v [Releases](../../releases). Průběžné buildy z každého pushe jsou v [Actions](../../actions) → běh → Artifacts.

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
