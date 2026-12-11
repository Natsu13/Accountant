# Accountant server

Synchronizační server pro aplikaci Accountant. Je to **šifrovaný sklad**: data se šifrují v aplikaci
a ve webu (end-to-end), server je nikdy nevidí — ukládá jen šifrované balíčky, hashe a pořadí změn.
Návrh: [`docs/sync-design.md`](../docs/sync-design.md), formát: [`docs/crypto-format.md`](../docs/crypto-format.md).

Nároky: Python 3.10+, SQLite, v klidu kolem 50 MB RAM.

## Spuštění

```bash
pip install .
accountant-server init-config            # vytvoří accountant.toml
accountant-server -c accountant.toml serve
```

Nebo Docker + Caddy s automatickým HTTPS: uprav doménu v `Caddyfile` a `docker compose up -d`.

**HTTPS je povinné.** Aplikace se bez HTTPS připojí jen k `localhost` a adresám v domácí síti.
Buď nastav `tls_cert` / `tls_key`, nebo server dej za reverzní proxy (Caddy, nginx) a zapni `trust_proxy`.

## Režimy

| `mode` | chování |
|---|---|
| `single` | první registrovaný účet je vlastník, pak se registrace zavře |
| `multi` | víc lidí; `registration` = `open` / `invite` / `closed` |

Každé nastavení jde přepsat proměnnou prostředí `ACCOUNTANT_<NÁZEV>` (např. `ACCOUNTANT_MODE=multi`).

### Web

Webová verze (TypeScript, `webapp/`) běží na stejné adrese jako API, takže není potřeba CORS:

```bash
./gradlew :shared:jsBrowserProductionLibraryDistribution   # sdílená logika z Kotlinu
cd webapp && npm ci && npm run build               # nový web (TypeScript)
ACCOUNTANT_WEB_DIR=webapp/dist accountant-server serve
```

Bez `web_dir` server web neservíruje. Data se dešifrují až v prohlížeči. Kurzy ČNB stahuje server pro přihlášené (`/v1/rates/cnb`, cache 30 min).

## Správa

```bash
accountant-server verify                 # ověří, že vše uložené je šifrované
accountant-server users list             # účty, využité místo, 2FA
accountant-server users block|unblock|delete|admin <email>
accountant-server users quota <email> <MB>   # 0 = bez limitu, -1 = výchozí
accountant-server invite create --days 7 --note "pro Petra"
accountant-server purge                  # staré tombstony a prošlé relace (běží i samo 1× denně)
```

Správce vidí jen e-maily, velikosti a časy — obsah dat ne.

## API

Popis všech endpointů: `/v1/docs` (OpenAPI). Informace o serveru pro aplikaci: `/.well-known/accountant`.

## Zálohy serveru

Stačí kopírovat složku `data/` (SQLite v režimu WAL: pro konzistentní kopii použij `sqlite3 accountant.db ".backup záloha.db"`).
Data jsou šifrovaná, zálohu je bezpečné uložit kamkoliv.

## Testy

```bash
pip install -e .[dev]
pytest
```
