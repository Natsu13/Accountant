/// <reference types="vite/client" />
import { mount } from 'svelte'
import './app.css'
import App from './App.svelte'

mount(App, { target: document.getElementById('app')! })

// Instalace jako aplikace (PWA) a spuštění bez sítě
if ('serviceWorker' in navigator && !import.meta.env.DEV) navigator.serviceWorker.register('./sw.js').catch((e) => console.warn('SW', e))
