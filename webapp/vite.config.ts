import { defineConfig } from 'vite'
import { svelte } from '@sveltejs/vite-plugin-svelte'
import { fileURLToPath } from 'node:url'

// Vývoj: API běží na lokálním serveru, proxy drží stejný origin jako v produkci (server web servíruje sám).
const api = process.env.ACCOUNTANT_API ?? 'http://127.0.0.1:8797'
// Sdílená logika z Kotlinu: ./gradlew :shared:jsBrowserProductionLibraryDistribution
const shared = fileURLToPath(new URL('../shared/build/dist/js/productionLibrary/accountant-shared.mjs', import.meta.url))

export default defineConfig({
  plugins: [svelte()],
  base: './',
  resolve: { alias: { 'accountant-shared': shared }, dedupe: ['libsodium-wrappers-sumo'] },
  server: { proxy: { '/v1': api, '/.well-known': api } },
  build: { target: 'es2022', outDir: 'dist' },
  test: { environment: 'node', server: { deps: { inline: [/productionLibrary/] } } },
})
