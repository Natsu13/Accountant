/// <reference types="vite/client" />
import { mount } from 'svelte'
import './app.css'
import App from './App.svelte'

// veřejný odkaz na fakturu (/f/<id>#klíč): samostatná stránka bez přihlášení a bez instalace aplikace
const publicInvoice = /\/f\/[A-Za-z0-9_-]+\/?$/.test(location.pathname)
if (publicInvoice) {
  import('./screens/PublicInvoice.svelte').then((m) => mount(m.default, { target: document.getElementById('app')! }))
} else {
  mount(App, { target: document.getElementById('app')! })
}

// Instalace jako aplikace (PWA) a spuštění bez sítě
if (!publicInvoice && 'serviceWorker' in navigator && !import.meta.env.DEV) navigator.serviceWorker.register('./sw.js').catch((e) => console.warn('SW', e))
