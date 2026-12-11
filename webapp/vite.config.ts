import { defineConfig } from 'vite'
import { svelte } from '@sveltejs/vite-plugin-svelte'

// Vývoj: API běží na lokálním serveru, proxy drží stejný origin jako v produkci (server web servíruje sám).
const api = process.env.ACCOUNTANT_API ?? 'http://127.0.0.1:8797'

export default defineConfig({
  plugins: [svelte()],
  base: './',
  server: { proxy: { '/v1': api, '/.well-known': api } },
  build: { target: 'es2022', outDir: 'dist' },
  test: { environment: 'node' },
})
