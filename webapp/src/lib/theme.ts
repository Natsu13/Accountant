// Barva ikony (sdílené nastavení appIcon, settings/AppIcons.kt) = barvy webu; světlý / tmavý režim jen pro tenhle prohlížeč.
export const APP_ICONS: [string, string, string | null][] = [
  ['DEFAULT', 'Modrá (výchozí)', '#1E88E5'], ['DYNAMIC', 'Barvy systému', null], ['GREEN', 'Zelená', '#2E7D32'], ['BLUE', 'Tmavě modrá', '#1565C0'],
  ['PURPLE', 'Fialová', '#6A1B9A'], ['PINK', 'Růžová', '#AD1457'], ['RED', 'Červená', '#C62828'], ['ORANGE', 'Oranžová', '#EF6C00'],
  ['TEAL', 'Tyrkysová', '#00796B'], ['GRAY', 'Tmavě šedá', '#37474F'],
]
/** „Barvy systému“ web nemá (barvy tapety zná jen Android) → paleta aplikace bez nich. */
const SYSTEM_SEED = '#3557A8'
export const iconColor = (key: string | undefined) => APP_ICONS.find((x) => x[0] === key)?.[2] ?? (key === 'DYNAMIC' ? SYSTEM_SEED : '#1E88E5')

export type ThemeMode = 'system' | 'light' | 'dark'
export const themeMode = (): ThemeMode => (localStorage.getItem('theme') as ThemeMode) || 'system'

export function applyTheme(appIcon: string | undefined, mode: ThemeMode = themeMode()) {
  const seed = iconColor(appIcon), root = document.documentElement
  root.style.setProperty('--seed', seed)
  if (mode === 'system') delete root.dataset.theme; else root.dataset.theme = mode
  document.querySelector('meta[name="theme-color"]')?.setAttribute('content', seed)
  // ikona v záložce stejnou barvou jako v telefonu
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108"><rect width="108" height="108" rx="24" fill="${seed}"/>` +
    `<g transform="translate(54 54) scale(.95) translate(-54 -54)" fill="#fff" fill-rule="evenodd"><path d="M30 38h48a4 4 0 0 1 4 4v28a4 4 0 0 1-4 4H30a4 4 0 0 1-4-4V42a4 4 0 0 1 4-4zM30 46v4h48v-4zM62 60a4 4 0 1 0 8 0a4 4 0 1 0-8 0z"/></g></svg>`
  let link = document.querySelector<HTMLLinkElement>('link[rel="icon"]')
  if (!link) { link = document.createElement('link'); link.rel = 'icon'; document.head.append(link) }
  link.type = 'image/svg+xml'; link.href = 'data:image/svg+xml,' + encodeURIComponent(svg)
}
