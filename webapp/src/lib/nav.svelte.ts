// Hlavní menu: stránky, jejich pořadí a co je schované pod „Více“.
import { app } from './state.svelte'
import { setSetting } from './records'

export interface Page { path: string; label: string; icon: string }
/** Nastavení má v menu pevné místo dole, proto není v seznamu. */
export const SETTINGS: Page = { path: '/nastaveni', label: 'Nastavení', icon: 'M19.14 12.94a7 7 0 0 0 0-1.88l2.03-1.58-1.92-3.32-2.39.96a7 7 0 0 0-1.62-.94L14.88 3.6h-3.84l-.36 2.54a7 7 0 0 0-1.62.94l-2.39-.96-1.92 3.32 2.03 1.58a7 7 0 0 0 0 1.88l-2.03 1.58 1.92 3.32 2.39-.96c.5.38 1.04.7 1.62.94l.36 2.54h3.84l.36-2.54a7 7 0 0 0 1.62-.94l2.39.96 1.92-3.32zM12.96 15.5a3.5 3.5 0 1 1 0-7 3.5 3.5 0 0 1 0 7' }
const PAGES: Page[] = [
  { path: '/', label: 'Přehled', icon: 'M3 13h8V3H3zm0 8h8v-6H3zm10 0h8V11h-8zm0-18v6h8V3z' },
  { path: '/pohyby', label: 'Pohyby', icon: 'M3 6h18v2H3zm0 5h18v2H3zm0 5h12v2H3z' },
  { path: '/ucty', label: 'Účty', icon: 'M21 7H3V5h18zm0 2H3v10h18zM5 13h6v2H5z' },
  { path: '/kalendar', label: 'Kalendář', icon: 'M19 4h-1V2h-2v2H8V2H6v2H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V6a2 2 0 0 0-2-2m0 16H5V9h14zM7 11h5v5H7z' },
  { path: '/plany', label: 'Plány', icon: 'M19 4h-1V2h-2v2H8V2H6v2H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V6a2 2 0 0 0-2-2m0 16H5V10h14zm-9-8H7v3h3z' },
  { path: '/faktury', label: 'Faktury', icon: 'M19.5 3.5 18 2l-1.5 1.5L15 2l-1.5 1.5L12 2l-1.5 1.5L9 2 7.5 3.5 6 2 4.5 3.5 3 2v20l1.5-1.5L6 22l1.5-1.5L9 22l1.5-1.5L12 22l1.5-1.5L15 22l1.5-1.5L18 22l1.5-1.5L21 22V2zM19 19.09H5V4.91h14zM6 15h12v2H6zm0-4h12v2H6zm0-4h12v2H6z' },
  { path: '/dane', label: 'Daně', icon: 'M7.5 4A3.5 3.5 0 1 0 7.5 11 3.5 3.5 0 0 0 7.5 4m0 5a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3m9 4a3.5 3.5 0 1 0 0 7 3.5 3.5 0 0 0 0-7m0 5a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3M5.41 20 4 18.59 18.59 4 20 5.41z' },
  { path: '/rozpocty', label: 'Rozpočty', icon: 'M11 2v20a10 10 0 0 1 0-20m2 0v9h9a10 10 0 0 0-9-9m0 11v9a10 10 0 0 0 9-9z' },
  { path: '/majetek', label: 'Majetek', icon: 'm16 6 2.29 2.29-4.88 4.88-4-4L2 16.59 3.41 18l6-6 4 4 6.3-6.29L22 12V6z' },
  { path: '/uzaverka', label: 'Uzávěrka', icon: 'M22 5.18 10.59 16.6l-4.24-4.24 1.41-1.41 2.83 2.83 10-10zM12 20a8 8 0 1 1 4.55-14.58l1.44-1.44A10 10 0 1 0 22 12c0-.86-.11-1.69-.31-2.49l-1.7 1.7c.01.26.01.53.01.79a8 8 0 0 1-8 8' },
  { path: '/neobvykle', label: 'Neobvyklé', icon: 'M12 22a2 2 0 0 0 2-2h-4a2 2 0 0 0 2 2m6-6v-5c0-3.07-1.63-5.64-4.5-6.32V4a1.5 1.5 0 0 0-3 0v.68C7.64 5.36 6 7.92 6 11v5l-2 2v1h16v-1zm-5 0h-2v-2h2zm0-4h-2V8h2z' },
  { path: '/zaruky', label: 'Záruky', icon: 'M12 1 3 5v6c0 5.55 3.84 10.74 9 12 5.16-1.26 9-6.45 9-12V5zm-2 16-4-4 1.41-1.41L10 14.17l6.59-6.59L18 9z' },
  { path: '/cile', label: 'Cíle', icon: 'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20m0 18a8 8 0 1 1 0-16 8 8 0 0 1 0 16m0-14a6 6 0 1 0 0 12 6 6 0 0 0 0-12m0 10a4 4 0 1 1 0-8 4 4 0 0 1 0 8m0-6a2 2 0 1 0 0 4 2 2 0 0 0 0-4' },
  { path: '/vylety', label: 'Výlety', icon: 'M17 6h-2V3a1 1 0 0 0-1-1h-4a1 1 0 0 0-1 1v3H7a2 2 0 0 0-2 2v11a2 2 0 0 0 2 2 1 1 0 0 0 2 0h6a1 1 0 0 0 2 0 2 2 0 0 0 2-2V8a2 2 0 0 0-2-2M9.5 18H8V9h1.5zm3.25 0h-1.5V9h1.5zM13.5 6h-3V3.5h3zM16 18h-1.5V9H16z' },
  { path: '/statistiky', label: 'Statistiky', icon: 'M3 13h4v8H3zm7-6h4v14h-4zm7 3h4v11h-4zM3 3h18v2H3z' },
  { path: '/poznamky', label: 'Poznámky', icon: 'M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8zm2 16H8v-2h8zm0-4H8v-2h8zm-3-5V3.5L18.5 9z' },
  { path: '/kategorie', label: 'Kategorie', icon: 'M12 2 6.5 11h11zm5.5 11a4.5 4.5 0 1 0 0 9 4.5 4.5 0 0 0 0-9M3 13.5h8v8H3z' },
  { path: '/dnes', label: 'Dnes utratit', icon: 'M19 3h-1V1h-2v2H8V1H6v2H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V5a2 2 0 0 0-2-2m0 16H5V8h14zM7 10h5v5H7z' },
  { path: '/pujcky', label: 'Půjčky', icon: 'M10 20v-6h4v6h5v-8h3L12 3 2 12h3v8z' },
  { path: '/energie', label: 'Energie', icon: 'M11 21h-1l1-7H7.5c-.88 0-.33-.75-.31-.78C8.48 10.94 10.42 7.54 13.01 3h1l-1 7h3.51c.4 0 .62.19.4.66C12.97 17.55 11 21 11 21' },
  { path: '/poukazy', label: 'Poukazy', icon: 'M20 4H4a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V6a2 2 0 0 0-2-2m0 14H4v-6h16zm0-10H4V6h16z' },
  { path: '/nakup', label: 'Nákup', icon: 'M7 18a2 2 0 1 0 0 4 2 2 0 0 0 0-4m10 0a2 2 0 1 0 0 4 2 2 0 0 0 0-4M7.17 14.75l.03-.12.9-1.63h7.45c.75 0 1.41-.41 1.75-1.03l3.86-7.01L19.42 4 16.3 9.65l-.78 1.35H8.53L4.27 2H1v2h2l3.6 7.59-1.35 2.45C4.52 15.37 5.48 17 7 17h12v-2H7.42a.25.25 0 0 1-.25-.25' },
  { path: '/cenik', label: 'Ceník', icon: 'M21.41 11.58l-9-9A2 2 0 0 0 11 2H4a2 2 0 0 0-2 2v7c0 .55.22 1.05.59 1.42l9 9a2 2 0 0 0 2.82 0l7-7a2 2 0 0 0 0-2.84M5.5 7A1.5 1.5 0 1 1 5.5 4a1.5 1.5 0 0 1 0 3' },
  { path: '/dph', label: 'Sazby DPH', icon: 'M4 4h16v16H4zm2 2v12h12V6zm2.5 1.5a2 2 0 1 1 0 4 2 2 0 0 1 0-4m7 5a2 2 0 1 1 0 4 2 2 0 0 1 0-4M7.6 15 15 7.6 16.4 9 9 16.4z' },
  { path: '/lide', label: 'Lidé', icon: 'M16 11a3 3 0 1 0 0-6 3 3 0 0 0 0 6m-8 0a3 3 0 1 0 0-6 3 3 0 0 0 0 6m0 2c-2.33 0-7 1.17-7 3.5V19h14v-2.5C15 14.17 10.33 13 8 13m8 0c-.29 0-.62.02-.97.05C16.19 13.89 17 15.02 17 16.5V19h6v-2.5c0-2.33-4.67-3.5-7-3.5' },
]

/** Všechny stránky menu (bez Nastavení). */
export const allPages: readonly Page[] = PAGES

/** Je [path] v menu ta, na které uživatel je (i na jejích podstránkách)? [page] = první část adresy. */
export const isOn = (page: string, path: string) => ('/' + page) === path || (path === '/ucty' && (page === 'typy' || page === 'import-banky')) || (path === '/kalendar' && page === 'vyhled') || (path === '/plany' && page === 'predplatne') || (path === '/pohyby' && page === 'uctenka') || (path === '/faktury' && (page === 'odberatele' || page === 'faktury-nastaveni')) || (path === '/nastaveni' && (page === 'synchronizace' || page === 'kurzy' || page === 'sprava')) || (path === '/' && page === '')

/** Rozložení menu: „/,/pohyby|/cile“ – před svislítkem v menu, za ním pod „Více“. */
export interface NavLayout { shown: Page[]; hidden: Page[] }
/** Ve výchozím menu rovnou pod „Více“, ať není hlavní menu dlouhé. */
const EXTRA = ['/dnes', '/pujcky', '/energie', '/poukazy', '/nakup', '/cenik', '/dph']
export const defaultLayout = (): NavLayout => ({ shown: PAGES.filter((p) => !EXTRA.includes(p.path)), hidden: PAGES.filter((p) => EXTRA.includes(p.path)) })
export function parseLayout(raw: string | undefined): NavLayout {
  if (!raw) return defaultLayout()
  const [a, b = ''] = raw.split('|')
  const pick = (x: string) => [...new Set(x.split(','))].map((p) => PAGES.find((q) => q.path === p)).filter((p) => !!p)
  const shown = pick(a), hidden = pick(b).filter((p) => !shown.includes(p))
  // stránky přidané v novější verzi webu, než je uložené rozložení
  return { shown, hidden: [...hidden, ...PAGES.filter((p) => !shown.includes(p) && !hidden.includes(p))] }
}
const format = (l: NavLayout) => [l.shown, l.hidden].map((x) => x.map((p) => p.path).join(',')).join('|')

/** Synchronizuje se mezi prohlížeči (pole „webNav“ ve sdíleném nastavení, telefon ho nechává být). */
export const loadLayout = () => parseLayout(app.settings?.raw.webNav)
export const saveLayout = (l: NavLayout) => setSetting('webNav', format(l) === format(defaultLayout()) ? '' : format(l))

/** Otevřený editor menu (jde spustit i z Nastavení). */
export const navUi = $state({ editing: false })
