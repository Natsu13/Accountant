# Nápady a vylepšení

Sepsáno 17. 12. 2026 po opravách potvrzování plánů a dolní lišty. Seřazeno podle priority: nahoře věci,
které můžou tiše ztratit nebo zkreslit data, dole nové funkce.

## 1. Opravy a rizika (nejdřív)

### Sync: kolize ID pohybu mezi zařízeními ztratí pohyb
Když dvě zařízení potvrdí stejný termín (nebo zapíšou pohyb se stejným názvem ve stejný den), obě navrhnou stejné
ID (`kickstarter_20261217`). Sloupec `alias` je unikátní, takže stažený záznam se při zápisu
(`RecordCodec.write`, `CONFLICT_ABORT`) nezapíše. V historii syncu je jen „1 chyb“ a pohyb v tom zařízení chybí.
**Opraveno:** při stažení se záznam s větším uid přejmenuje (`_2`) na všech zařízeních stejně (E2E test
`sameAliasOnTwoDevices`). Zbývá stejný problém u výjimek termínu (unikátní plán + datum termínu).

### Stejný termín potvrzený dvakrát
Potvrzení z telefonu i webu (nebo automatické potvrzení na dvou zařízeních) vytvoří dva pohyby ke stejnému termínu.
Nic na to neupozorní a v přehledu je výdaj dvakrát.
**Návrh:** po syncu najít pohyby se stejným plánem a termínem a nabídnout sloučení (ponechat ten s ručně zadanou částkou).

### Historie syncu: srozumitelnější čísla
- „Staženo“ počítá i vlastní záznamy, které server jen vrátil zpět (ozvěna odeslaného). Číslo pak působí,
  jako by data měnil někdo jiný. Ozvěny nepočítat nebo je ukázat zvlášť.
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
s možností odpojit by zabránil podobným překvapením.

## 2. Vylepšení stávajících funkcí

- **Plány v cizí měně:** ukládat k potvrzení i skutečný kurz (částka v Kč ÷ částka v USD) a ukázat rozdíl proti
  kurzu ČNB – je vidět, kolik si bere banka.
- **Přehled předplatného:** souhrn všech opakovaných výdajů za měsíc a rok, seřazený podle ceny, se zdražením za
  poslední rok (data už jsou v historii cen).
- **Dolní lišta:** sekce otevřené tlačítkem z jiné sekce (Kalendář → Plány) otevírat jako tab, ať je chování
  stejné jako z „Více“.
- **Rychlé potvrzení z oznámení:** u připomínky splatnosti tlačítka „Zaplaceno“ a „Jiná částka“ přímo v oznámení.
- **Widget:** varianta „čeká na potvrzení“ s tlačítkem potvrzení.
- **Hledání napříč aplikací:** jedno pole pro pohyby, plány, faktury, poznámky i položky účtenek.

## 3. Nové funkce

- **Automatický import z banky přes API:** Fio má veřejné API s tokenem – stahovat pohyby samo (denně
  na pozadí) a párovat stejně jako import výpisu. Token jen v šifrovaném úložišti.
- **Čtení bankovních oznámení:** volitelný NotificationListener pro aplikace bank (platba kartou → návrh
  pohybu s částkou a obchodem, potvrdit jedním klepnutím).
- **Vývoj majetku:** graf součtu všech účtů v čase (čisté jmění) včetně dluhů od lidí.
- **Záruky a doklady:** u položky účtenky datum konce záruky a upozornění před koncem; hledání „kde mám účtenku
  od pračky“.
- **Fakturace – DPH a daně:** přehled DPH za období a podklad pro daňové přiznání OSVČ (příjmy za rok, paušál).
  Pokud jsi plátce, export kontrolního hlášení.
- **Sdílený rozpočet domácnosti:** sdílení vybraných účtů a plánů s dalším uživatelem na stejném serveru
  (server už umí víc uživatelů; chybí sdílený trezor a práva).
- **Scénáře výhledu:** „co když“ – dočasně přidat plánovanou platbu nebo výpadek příjmu a vidět dopad na výhled
  bez zápisu do dat.

## 4. Technické

- **Test syncu na dvou zařízeních:** E2E test se dvěma klienty proti testovacímu serveru (kolize ID, dvojí
  potvrzení, smazání vs. úprava) – většina výše popsaných chyb by se chytila automaticky.
- **Test editoru pohybu:** unit test, že uložení zachová všechna pole, která editor neukazuje (aby se oprava
  `7bfe03e` nerozbila při přidání nového sloupce).
- **Kontrola sekcí v liště:** test na přepínání tabů po otevření sekce z jiné sekce (oprava `1d2d00d`).
