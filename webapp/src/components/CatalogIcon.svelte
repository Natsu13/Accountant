<script lang="ts" module>
  import { CATALOG } from '../lib/iconCatalog'
  const PATHS = new Map(CATALOG.map((x) => [x[0], x[2]]))
</script>

<script lang="ts">
  // Ikona z katalogu aplikace (IconCatalog.kt) podle klíče; neznámý klíč = peněženka jako v aplikaci.
  let { name, size = 22 }: { name: string; size?: number } = $props()
</script>

<svg viewBox="0 0 24 24" width={size} height={size} aria-hidden="true"><path d={PATHS.get(name) ?? PATHS.get('other')} fill="currentColor" /></svg>

<style>svg { flex: none; display: inline-block; vertical-align: middle; }</style>
