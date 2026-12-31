// Sekce a jednotlivá nastavení, která jdou najít hledáním (SearchPlaces v aplikaci).
import type { IconName } from '../components/Icon.svelte'
import { K } from './shared'
import type { Page } from './nav.svelte'

/** [words] = další slova, podle kterých se místo najde; ikona je jméno z Icon, nebo rovnou cesta z menu. */
export interface Place { label: string; path: string; words: string; setting: boolean; icon?: IconName; d?: string }

const SECTION_WORDS: Record<string, string> = {
  '/': 'domů widgety dlaždice', '/pohyby': 'transakce platby výdaje příjmy převody historie', '/ucty': 'peněženka banka zůstatek',
  '/kalendar': 'dny termíny', '/plany': 'plánované pohyby trvalé příkazy opakované', '/faktury': 'fakturace dobropis záloha',
  '/rozpocty': 'limity', '/majetek': 'vývoj čisté jmění graf', '/uzaverka': 'měsíční kontrola', '/neobvykle': 'upozornění zdražení dvakrát duplicitní platba nad průměrem', '/vylety': 'projekty dovolená cesta rekonstrukce štítek rozpočet', '/dane': 'dph daňové přiznání osvč paušál kontrolní hlášení obrat', '/dnes': 'kolik můžu denní limit výplata rezerva útrata', '/pujcky': 'hypotéka úvěr úrok splátka fixace dluh', '/energie': 'zálohy elektřina plyn voda odečet měřič přeplatek nedoplatek', '/nakup': 'nákupní kalkulačka košík co koupit obchod účtenka sleva rozdělit', '/cenik': 'zboží služby položky rychlá faktura prodej kasa', '/dph': 'daň procenta sazba země', '/poukazy': 'dárkové karty věrnostní čárový kód slevy',
  '/zaruky': 'reklamace doklady účtenky', '/cile': 'spořicí spoření úspory',
  '/statistiky': 'grafy tok peněz ceny z účtenek', '/poznamky': 'výpočty kalkulačka', '/kategorie': 'podkategorie barvy', '/lide': 'dluhy půjčky osoby',
}
const section = (label: string, path: string, icon: IconName, words: string): Place => ({ label, path, icon, words, setting: false })
const setting = (label: string, path: string, icon: IconName, words: string): Place => ({ label, path, icon, words, setting: true })

const EXTRA: Place[] = [
  section('Nákupní seznam', '/nakup/seznam', 'check', 'co koupit nákup obchod'),
  section('Odběratelé', '/odberatele', 'people', 'klienti zákazníci ares ič'),
  section('Výhled zůstatku', '/vyhled', 'showChart', 'předpověď budoucnost'),
  section('Roční přehled', '/statistiky/rok', 'chart', 'statistiky souhrn roku největší výdaje obchody ušetřeno'),
  section('Osobní inflace', '/statistiky/inflace', 'showChart', 'zdražení zdražování ceny nákup účtenky čsú'),
  section('Předplatné', '/predplatne', 'subscriptions', 'pravidelné platby'),
  section('Import výpisu', '/import-banky', 'upload', 'banka csv pdf air bank'),
  section('Kurzy měn', '/kurzy', 'chart', 'čnb euro dolar převod'),
  section('Najít účtenku podle kódu', '/uctenka', 'image', 'qr čárový kód fotka paragon'),
  section('Synchronizace', '/synchronizace', 'sync', 'stav zařízení konflikty server'),
  setting('Barva webu a ikona aplikace', '/nastaveni/barva', 'palette', 'vzhled'),
  setting('Světlý a tmavý režim', '/nastaveni/rezim', 'dark', 'vzhled motiv'),
  setting('Upravit menu', '/nastaveni/menu', 'tune', 'navigace pořadí skrýt lišta'),
  setting('Výchozí měna', '/nastaveni/mena', 'payments', 'koruna euro'),
  setting('Desetinný oddělovač', '/nastaveni/oddelovac', 'calculate', 'čárka tečka čísla'),
  setting('Zobrazení kurzů', '/nastaveni/kurzy', 'chart', 'automaticky aktualizovat 100 jednotek čnb'),
  setting('Začátek rozpočtového měsíce', '/nastaveni/rozpocet', 'pie', 'výplata den rozpočty'),
  setting('Upozornění na plány', '/nastaveni/upozorneni', 'alarm', 'notifikace připomenutí dní předem'),
  setting('Barvy kalendáře', '/nastaveni/kalendar', 'event', 'červená zelená hranice součet optimistický zůstatek'),
  setting('Zamknout po nečinnosti', '/nastaveni/zamek', 'lock', 'zámek zabezpečení prohlížeč'),
  setting('Export zálohy', '/nastaveni/export', 'download', 'stáhnout zip'),
  setting('Import zálohy', '/nastaveni/import', 'upload', 'obnovit zip json'),
  setting('Zabezpečení a změna hesla', '/synchronizace/zabezpeceni', 'lock', 'klíč otisk šifrování'),
  setting('Typy účtů', '/typy', 'tune', 'šablony pole'),
  section('Přijaté doklady', '/prijate', 'file', 'odpočet dph na vstupu nákupy výdaje účtenka isdoc dodavatel'),
  section('Přiznání k dani a pojištění', '/priznani', 'file', 'daň z příjmů daňové přiznání přehled osvč sociální zdravotní pojištění pojišťovna vzp čssz xml epo finanční úřad'),
  section('Export faktur', '/faktury-export', 'download', 'hromadný pdf zip excel csv isdoc pohoda účetní'),
  section('Import faktur', '/faktury-import', 'upload', 'fakturoid isdoc peppol ubl převod'),
  setting('Dodavatel na fakturách', '/faktury-nastaveni/SUPPLIER', 'people', 'nastavení fakturace dph plátce ič adresa'),
  setting('Číselné řady faktur', '/faktury-nastaveni/DOCS', 'file', 'nastavení fakturace doklady splatnost číslování'),
  setting('Vzhled faktur', '/faktury-nastaveni/LOOK', 'palette', 'nastavení fakturace šablona logo barva'),
  setting('Účet na fakturách', '/faktury-nastaveni/PAYMENT', 'bank', 'nastavení fakturace platby iban qr'),
  setting('Text upomínky', '/faktury-nastaveni/REMINDER', 'alarm', 'nastavení fakturace upomínky'),
]
const ADMIN: Place[] = [
  setting('Správa serveru', '/sprava', 'settings', 'oznámení registrace kvóty'),
  setting('Aktualizace serveru', '/sprava', 'upload', 'správa nová verze webu zip nahrát'),
  setting('Token pro nasazení', '/sprava', 'lock', 'správa aktualizace serveru skript automaticky'),
  setting('Uživatelé serveru', '/sprava/uzivatele', 'people', 'správa místo'),
  setting('Daňové roky', '/sprava/dane', 'file', 'správa daně sazby průměrná mzda minimum vzorce šablona xml přiznání čssz editor'),
  setting('Pozvánky', '/sprava/pozvanky', 'personAdd', 'správa registrace'),
]

/** [pages] = stránky menu včetně Nastavení. Nejdřív shoda v názvu, pak podle dalších slov; jinak sekce před nastavením. */
export function findPlaces(query: string, admin: boolean, pages: readonly Page[]): Place[] {
  const sections = pages.map((p): Place => ({ label: p.label, path: p.path, d: p.icon, words: SECTION_WORDS[p.path] ?? '', setting: false }))
  return [...sections, ...EXTRA, ...(admin ? ADMIN : [])]
    .map((p) => ({ p, rank: K.placeRank(p.label, p.words, query) })).filter((x) => x.rank >= 0)
    .sort((a, b) => a.rank - b.rank).map((x) => x.p)
}
