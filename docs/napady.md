# Nápady a vylepšení

Sepsáno 17. 12. 2026 po opravách potvrzování plánů a dolní lišty. Seřazeno podle priority: nahoře věci,
které můžou tiše ztratit nebo zkreslit data, dole nové funkce.

## Pořadí (domluveno 17. 12. 2026)
1. ~~Vazba pohyb ↔ termín~~ (hotovo `6097d99`): zrušit potvrzení, spárovat s existujícím pohybem, štítky v editoru (plán, kód banky, oznámení).
2. ~~Automatické sloučení úplně stejných dvojitých potvrzení~~ (hotovo `95a0d4a`).
3. ~~Historie syncu – důvody chyb~~ (hotovo).
4. ~~Rychlé potvrzení z oznámení~~ (hotovo): zachycená platba – Zapsat/Upravit/Zahodit, zmizí po 30 min; připomínka termínu – Zaplaceno / Jiná částka (psaní přímo v oznámení).
5. ~~Přehled předplatného + podíly lidí~~ (hotovo): Plány → ikona Předplatné / Více; podíl osoby (částka nebo %) v editoru plánu, za potvrzený termín vznikne dluh „dluží mně“.
5b. ~~Příjem od osoby = splátka dluhu~~ (hotovo): pole „Od osoby“ u příjmu i plánu příjmu; z oznámení/výpisu se osoba pozná podle minulých příjmů se stejným názvem; splátka se spáruje s dluhem stejné částky i když přijde dřív (předplatba).
6. ~~Rozpočítání účtenky~~ (hotovo): v editoru vedle ceny položky tlačítko „1 ks“; část jde psát i z ceny („/ 5“, „50 %“, „cena / 2“, ukládá se výraz) – klepnutí/podržení otevře počet + jednotku (ks, kg, g, l, ml, bal, m) a „Platí“ osoba celá položka / jen část; osobě vznikne jeden dluh s rozpisem (značka items:<alias>).
7. ~~Vývoj majetku~~ (hotovo): Více → Vývoj majetku (web: Majetek) – čisté jmění v čase (všechny účty + dluhy lidí), 3 měsíce / rok / 3 roky / vše, po měsících. Vše z bodů 5–7 je i ve webové aplikaci.

## 1. Opravy a rizika (nejdřív)

### Sync: kolize ID pohybu mezi zařízeními ztratí pohyb
Když dvě zařízení potvrdí stejný termín (nebo zapíšou pohyb se stejným názvem ve stejný den), obě navrhnou stejné
ID (`kickstarter_20261217`). Sloupec `alias` je unikátní, takže stažený záznam se při zápisu
(`RecordCodec.write`, `CONFLICT_ABORT`) nezapíše. V historii syncu je jen „1 chyb“ a pohyb v tom zařízení chybí.
**Opraveno:** při stažení se záznam s větším uid přejmenuje (`_2`) na všech zařízeních stejně (E2E test
`sameAliasOnTwoDevices`). Výjimky termínu (unikátní plán + datum) se při kolizi sloučí: zůstane menší uid, hodnoty novější verze (E2E `exceptionCollisionMerged`).

### Stejný termín potvrzený dvakrát
Potvrzení z telefonu i webu (nebo automatické potvrzení na dvou zařízeních) vytvoří dva pohyby ke stejnému termínu.
Nic na to neupozorní a v přehledu je výdaj dvakrát.
**Návrh:** po syncu najít pohyby se stejným plánem a termínem a nabídnout sloučení (ponechat ten s ručně zadanou částkou).
**Rozhodnuto:** když jsou úplně stejné (plán, termín, účet, částka, směr), sloučit automaticky bez ptaní.

### Historie syncu: srozumitelnější čísla
- „Staženo“ počítá i vlastní záznamy, které server jen vrátil zpět (ozvěna odeslaného). Číslo pak působí,
  jako by data měnil někdo jiný. Ozvěny nepočítat nebo je ukázat zvlášť.
- **Priorita:** hlavně důvody chyb.
- „1 chyb“ neříká co. Uložit k běhu i tabulku, uid a důvod (např. „ID už existuje“) a ukázat je v rozpisu.

### Potvrzený termín jde jen těžko vrátit
U potvrzeného termínu chybí menu; vrátit ho jde jen smazáním pohybu.
**Návrh:** v menu termínu „Zrušit potvrzení“ (pohyb smazat, nebo jen odpojit od plánu).

### Odpojené pohyby (následek opravené chyby)
Pohyby upravené před opravou `7bfe03e` ztratily vazbu na plán a jejich termíny svítí jako nezaplacené.
**Návrh:** u nezaplaceného termínu nabídnout „Spárovat s existujícím pohybem“ (kandidáti: stejný účet, podobná
částka, ± pár dní). Hodí se i obecně, když se pohyb zapíše ručně dřív než potvrzení.

### Editor pohybu ukazuje vazby
Editor teď vazbu na plán a kód z banky zachová, ale nezobrazí. Malý štítek „Plán: Kickstarter · termín 19. 12.“
s možností odpojit by zabránil podobným překvapením. Štítek i pro pohyby, které přišly z oznámení banky
(„Z oznámení · Air Bank“).

## 2. Vylepšení stávajících funkcí

- ~~**Plány v cizí měně:** ukládat k potvrzení i skutečný kurz (částka v Kč ÷ částka v USD) a ukázat rozdíl proti
  kurzu ČNB – je vidět, kolik si bere banka.~~ (hotovo, i pro ostatní platby, oznámení a výpis)
- **Přehled předplatného:** souhrn všech opakovaných výdajů za měsíc a rok, seřazený podle ceny, se zdražením za
  poslední rok (data už jsou v historii cen). **Rozhodnuto: ano.** K předplatnému jde zapsat, kdo se na něm
  podílí a kolik mi dluží (např. sdílená rodinná licence) → měsíčně vznikne dluh dané osoby.
- ~~**Dolní lišta:** sekce otevřené tlačítkem z jiné sekce (Kalendář → Plány) otevírat jako tab, ať je chování
  stejné jako z „Více“.~~ (hotovo, `switchTab`; Zpět vede na přehled)
- **Rychlé potvrzení z oznámení:** u připomínky splatnosti tlačítka „Zaplaceno“ a „Jiná částka“ přímo v oznámení.
  **Rozhodnuto:** i pro zachycenou platbu z banky – vlastní oznámení se zjištěnými údaji (částka, obchodník, účet)
  a tlačítky (Zapsat / Upravit / Zahodit); po 30 minutách se samo smaže (timeoutAfter), ať tam nestraší.
- ~~**Widget „čeká na potvrzení“**~~ – hotovo (`WaitingWidget.kt`): platby z oznámení a splatné termíny plánů, každý řádek má ✓.
- ~~**Automatické potvrzování plateb z oznámení**~~ – hotovo (Nastavení → Párování z notifikací): společný přepínač a vlastní u každého
  pravidla; pohyb má v seznamu blesk a „automaticky“, v detailu štítek, z oznámení jde vrátit.
- ~~**Hledání napříč aplikací**~~ (hotovo): lupa na přehledu, v panelu Více i na webu nahoře (Ctrl+K); logika `GlobalSearch` ve sdíleném modulu.

## 3. Nové funkce

Seřazeno podle užitku. Banka je Air Bank (bez veřejného API), proto je nahoře čtení oznámení a import výpisu,
API jiných bank až na konci.

- ~~**Čtení oznámení bank**~~ – hotovo v1.9 (Nastavení → Párování z notifikací, víc bank, slova, náhled). Rozbor textu je odhad,
  doladit podle skutečných oznámení (jsou vidět v „Poslední zachycená oznámení“).
- **Rozpočítání účtenky mezi lidi:** u položek účtenky vybrat osobu nebo „napůl“ → rovnou vznikne dluh
  (účtenky po položkách i dluhy už existují, chybí propojení). **Rozhodnuto:** ovládání skryté pod podržením
  položky – „Přiřadit osobě“ (celá položka nebo jen část: počet kusů / částka) a nastavení jednotky ze seznamu
  (ks, kg, l, …) a počtu.
- ~~**Měsíční uzávěrka**~~ – hotovo (Více → Měsíční uzávěrka, web: Uzávěrka): pohyby bez kategorie s návrhem podle obchodníka,
  nepotvrzené termíny, kontrola zůstatků, rozpočty, shrnutí a uzavření měsíce; připomínka prvních 7 dní období.
  Uzavření se synchronizuje mezi telefonem a webem (rozdělaná kontrola zůstatků ne) a nic nezamyká.
- **Osobní inflace:** z cen na účtenkách spočítat meziroční zdražení vlastního košíku a porovnat s inflací ČSÚ.
- ~~**Výlety a projekty**~~ – hotovo (`Trips.kt`, Více → Výlety a projekty, web: Výlety): štítek s rozpočtem, měnou a termínem; kolik zbývá
  a kolik vychází na den, útrata podle kategorií, výdaje v termínu bez štítku jde přidat, nové výdaje v termínu dostanou štítek samy.
- ~~**Výlet v cizí měně a jeho dlaždice**~~ – hotovo: částky i v měně cílové země, vlastní kurz, osm dlaždic a tlačítko „Vytvořit přehled“
- ~~**Dluhy z výletu a vyúčtování**~~ – hotovo: pole Výlet u dluhu, kdo kolik dluží, vyúčtování pro jednoho člověka (PDF/stránka s QR platbou), filtr v exportu a dlaždice
- ~~**Upozornění na neobvyklé**~~ – hotovo (`Unusual.kt`, Více → Neobvyklé platby, web: Neobvyklé): zdražení pravidelné platby
  (i bez plánu, když byla třikrát stejná), stejná platba dvakrát ve stejný nebo další den, útrata v kategorii aspoň o polovinu nad průměrem
  šesti období. Telefon každou věc oznámí jednou, web ukazuje počet v menu; skrytí tlačítkem „V pořádku“ se synchronizuje.
- ~~**Rychlé zadání**~~ – hotovo (`QuickEntry.kt`, Nastavení → Rychlé zadání → Přidat dlaždici): dlaždice v rychlém nastavení
  otevře okénko, napíšeš „oběd 150“ a zapíše se výdaj; kategorie a účet podle minula, jdou změnit. Umí i výpočet, měnu a příjem s plusem.
- **Roční přehled:** hotovo (`YearlyReport.kt`, Více → Roční přehled, na webu Statistiky → Roční přehled).
- **Vývoj majetku:** graf součtu všech účtů v čase (čisté jmění) včetně dluhů od lidí. **Rozhodnuto: ano.**
- ~~**Záruky a doklady**~~ – hotovo (`Warranties.kt`, Více → Záruky, web: Záruky): délka záruky v nabídce položky účtenky, přehled
  podle konce, upozornění 30 dní předem, hledání položky ukáže i „záruka do“.
- ~~**Fakturace – DPH a daně**~~ – hotovo (`TaxReport.kt`, Více → Daně a DPH, web: Daně): nastavitelné u dodavatele (plátce / neplátce, paušál 80–30 %,
  skutečné výdaje, paušální daň, měsíc / čtvrtletí, štítek pro podnikání); příjmy a výdaje za rok, obrat k limitu, DPH na výstupu, rozpis A.4 / A.5.
- ~~**Import a hromadný export faktur**~~ – hotovo (Fakturoid XML, ISDOC, Peppol UBL → aplikace; PDF, Excel, CSV, ISDOC, Pohoda ven). Další formáty podle potřeby: Money S3, Abra Flexi.
- ~~**Soubory pro daň z příjmů a ČSSZ**~~ – hotovo pro rok 2026 (`TaxReturn.kt`, Daně → Přiznání a přehled pro ČSSZ).
  Zdravotní pojišťovna: výpočet a podklad k opsání hotový. Zbývá: měsíce s nemocenskou, pracující důchodce, nájem a kapitálové příjmy; každý rok nové sazby a schémata.
- ~~**Přijaté doklady a odpočet DPH**~~ – hotovo (`ReceivedDocs.kt`, Daně → Přijaté doklady).
- ~~**Soubory XML pro DPH**~~ – hotovo (`VatReturn.kt`, Daně a DPH). Zbývá: souhrnné hlášení, dodatečná podání, krácený odpočet, opravy nedobytných pohledávek (od 2027 nové příznaky v A.4 a B.2).
- **Sdílený rozpočet domácnosti:** sdílení vybraných účtů a plánů s dalším uživatelem na stejném serveru
  (server už umí víc uživatelů; chybí sdílený trezor a práva).
- ~~**Scénáře výhledu**~~ – hotovo (`Scenario.kt`, karta „Co když“ ve Výhledu, i na webu): nový výdaj nebo příjem, vynechaný plán v období,
  srovnání s výhledem beze změn; nic se nezapisuje.
- **Volitelně – API jiných bank:** automatické stahování pohybů tam, kde banka má API (Fio s tokenem,
  případně PSD2 agregátor). Pro Air Bank zatím nejde; nízká priorita.

## 4. Technické

- **Test syncu na dvou zařízeních:** E2E test se dvěma klienty proti testovacímu serveru (kolize ID, dvojí
  potvrzení, smazání vs. úprava) – většina výše popsaných chyb by se chytila automaticky.
- ~~**Test editoru pohybu:** unit test, že uložení zachová všechna pole, která editor neukazuje (aby se oprava
  `7bfe03e` nerozbila při přidání nového sloupce).~~ (hotovo, `EditorSaveTest`)
- ~~**Kontrola sekcí v liště:** test na přepínání tabů po otevření sekce z jiné sekce (oprava `1d2d00d`).~~ (hotovo, `SwitchTabTest` v androidTest)
