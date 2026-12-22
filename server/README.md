# Accountant server

Synchronizační server pro aplikaci Accountant a webovou verzi. Je to **šifrovaný sklad**: data se šifrují
v aplikaci a v prohlížeči (end-to-end), server je nikdy nevidí. Ukládá jen šifrované balíčky, hashe a pořadí změn.
Návrh: [`docs/sync-design.md`](../docs/sync-design.md), formát: [`docs/crypto-format.md`](../docs/crypto-format.md).

Stejný server je i v PHP pro běžný webhosting: [`server-php/`](../server-php/README.md).

Nároky: Python 3.10+, SQLite (je součástí Pythonu), v klidu kolem 50 MB RAM. Stačí malý VPS, Raspberry Pi nebo NAS.

## Zprovoznění krok za krokem

### 1. Rychlá zkouška na vlastním počítači (bez HTTPS)

```bash
cd server
python -m venv .venv
. .venv/bin/activate              # Windows: .venv\Scripts\activate
pip install .
ACCOUNTANT_MODE=multi ACCOUNTANT_REGISTRATION=open ACCOUNTANT_HOST=0.0.0.0 accountant-server serve
```

Server poběží na portu `8765`. Data ukládá do `./data`.

Bez HTTPS se aplikace připojí jen k adrese v domácí síti (`192.168.x.x`, `10.x.x.x`, `localhost`).
V aplikaci: **Více → Synchronizace → Vlastní server** → `http://192.168.1.10:8765` (IP adresa počítače) → **Ověřit server** → **Nový účet**.
Emulátor Androidu vidí počítač na adrese `http://10.0.2.2:8765`.

### 2. Server na internetu: Docker + Caddy (automatické HTTPS)

Potřebuješ doménu (např. `ucetnictvi.example.cz`) nasměrovanou na server a otevřené porty 80 a 443.

```bash
git clone https://github.com/Natsu13/Accountant.git
cd Accountant/server
```

1. V `Caddyfile` přepiš `accountant.example.cz` na svou doménu.
2. V `docker-compose.yml` nastav režim: `ACCOUNTANT_MODE: single` (jen ty) nebo `multi` (víc lidí).
3. Spusť:

```bash
docker compose up -d
docker compose logs -f accountant      # kontrola, že běží
```

Caddy sám získá certifikát Let's Encrypt. Data jsou ve složce `server/data`.
Aktualizace: `git pull && docker compose up -d --build`.

### 3. Webová verze (volitelné)

Web běží na stejné adrese jako API. K sestavení potřebuješ JDK 17+ (kvůli sdílené logice v Kotlinu) a Node.js 20+:

```bash
./gradlew :shared:jsBrowserProductionLibraryDistribution   # sdílená logika z Kotlinu → JS
cd webapp && npm ci && npm run build                        # výsledek je ve webapp/dist
```

- **Bez Dockeru:** `ACCOUNTANT_WEB_DIR=../webapp/dist accountant-server serve`
- **S Dockerem:** v `docker-compose.yml` odkomentuj řádky s `ACCOUNTANT_WEB_DIR` a `../webapp/dist:/web:ro`
  a dej `docker compose up -d`.

Web pak otevřeš na `https://tvoje-domena/`. Data se dešifrují až v prohlížeči.

### 4. První účet = správce

První registrovaný účet je automaticky **správce serveru**. Na webu má v **Nastavení → Server → Správa serveru**:

- přehled (místo na disku, velikost dat, aktivní uživatelé, neúspěšná přihlášení),
- **oznámení pro uživatele** (zobrazí se na webu i v aplikaci v Synchronizaci),
- registraci (otevřená / jen s pozvánkou / zavřená) a pozvánky,
- uživatele: kolik zabírají místa, kvóty, blokace, odhlášení, smazání,
- log přihlášení.

V režimu `single` se po prvním účtu registrace sama zavře.

### 5. Aktualizace ze Správy serveru

Od verze 1.17: na webu **Nastavení → Správa serveru → Aktualizace** přetáhni `accountant-server-python-<verze>.zip`
a potvrď heslem. Server se sám restartuje v nové verzi, včetně webu. Funguje i v Dockeru: nová verze se ukládá do
`data_dir/update`, nainstalovaný program se nepřepisuje. Když se nová verze nerozběhne, server se sám vrátí k předchozí;
vrátit ji jde i tlačítkem **Vrátit**. Novější nainstalovaný program (`git pull` + nové sestavení) má před starší
aktualizací přednost. Nové knihovny aktualizace neinstaluje; kdyby je verze potřebovala, balík se odmítne a napíše to.

Přijme se jen balík podepsaný klíčem vydavatele (`update_key`, výchozí je klíč tohoto projektu) a ne starší než běžící
verze; instalaci správce potvrdí heslem. `update_key = ""` aktualizace ze správy vypne. Kdo si server upravuje, vytvoří
si vlastní klíče (`python scripts/pack_server.py keygen`), veřejné části vloží do kódu (kam, vypíše příkaz) a balíky si podepisuje sám.

**Skriptem** (od verze 1.18): ve Správě serveru v části **Aktualizace** (Token pro nasazení) vytvoř token a soubor `deploy-token.txt` ulož
do `~/.accountant-update-keys`. `python scripts/pack_server.py deploy` pak nahraje sestavený balík a počká, až server naběhne.
Token umí jen nainstalovat podepsaný balík a zjistit verzi; jde kdykoli zneplatnit a použití je v logu přihlášení.

Server musí běžet přes `accountant-server serve` (tak ho spouští i Docker a služba níže).

### Bez Dockeru jako služba (Linux, systemd)

```bash
sudo useradd -r -m -d /opt/accountant accountant
sudo -u accountant python3 -m venv /opt/accountant/venv
sudo -u accountant /opt/accountant/venv/bin/pip install ./server
sudo -u accountant /opt/accountant/venv/bin/accountant-server init-config /opt/accountant/accountant.toml
```

V `accountant.toml` nastav `data_dir = "/opt/accountant/data"`, `mode` a případně `web_dir`.
Pak vytvoř `/etc/systemd/system/accountant.service`:

```ini
[Unit]
Description=Accountant server
After=network.target

[Service]
User=accountant
ExecStart=/opt/accountant/venv/bin/accountant-server -c /opt/accountant/accountant.toml serve
Restart=on-failure

[Install]
WantedBy=multi-user.target
```

```bash
sudo systemctl enable --now accountant
```

HTTPS řeš reverzní proxy (Caddy: `ucetnictvi.example.cz { reverse_proxy 127.0.0.1:8765 }`, nginx podobně)
a v konfiguraci zapni `trust_proxy = true`. Nebo nastav `tls_cert` / `tls_key` přímo.

## Konfigurace

`accountant-server init-config` vytvoří `accountant.toml` se všemi volbami. Každou jde přepsat proměnnou
prostředí `ACCOUNTANT_<NÁZEV>` (např. `ACCOUNTANT_MODE=multi`).

| volba | výchozí | význam |
|---|---|---|
| `mode` | `single` | `single` = jeden vlastník, `multi` = víc lidí |
| `registration` | `invite` | jen `multi`: `open` / `invite` / `closed` (jde měnit i ve Správě serveru) |
| `data_dir` | `./data` | databáze, šifrované soubory a tajemství serveru |
| `host`, `port` | `127.0.0.1`, `8765` | kde server poslouchá (`0.0.0.0` = ze sítě) |
| `tls_cert`, `tls_key` | prázdné | certifikát pro HTTPS bez proxy |
| `trust_proxy` | `false` | věřit `X-Forwarded-For/Proto` od reverzní proxy |
| `web_dir` | prázdné | složka se sestaveným webem (`webapp/dist`) |
| `default_quota_mb` | `2048` | místo na uživatele, `0` = bez limitu |
| `max_upload_mb` | `25` | největší soubor (fotka účtenky, příloha) |
| `files_enabled` | `true` | `false` = jen data, soubory (fotky účtenek, přílohy) server nepřijme; aplikace i web to při připojení ukážou. Jde přepnout i ve Správě serveru |
| `update_key` | klíč projektu | čí podepsané balíky jde nainstalovat ze Správy serveru, prázdné = vypnuto |
| `name` | `Accountant server` | název, který uvidí aplikace |

**HTTPS je na internetu povinné.** Aplikace se bez něj připojí jen k adresám v domácí síti.

## Správa z příkazové řádky

```bash
accountant-server verify                 # ověří, že vše uložené je šifrované
accountant-server users list             # účty, využité místo, 2FA
accountant-server users block|unblock|delete|admin <email>
accountant-server users quota <email> <MB>   # 0 = bez limitu, -1 = výchozí
accountant-server invite create --days 7 --note "pro Petra"
accountant-server purge                  # staré tombstony a prošlé relace (běží i samo 1× denně)
```

S Dockerem: `docker compose exec accountant accountant-server users list`.

Správce vidí jen e-maily, velikosti a časy, obsah dat ne.

## API

Popis všech endpointů: `/v1/docs` (OpenAPI). Informace o serveru pro aplikaci: `/.well-known/accountant`.
Kurzy ČNB stahuje server pro přihlášené (`/v1/rates/cnb`, `/v1/rates/cnb/{rok}`), prohlížeč je kvůli CORS stáhnout neumí.

## Zálohy serveru

Stačí kopírovat složku `data/`. SQLite běží v režimu WAL, takže pro konzistentní kopii použij
`sqlite3 accountant.db ".backup záloha.db"`. Data jsou šifrovaná, zálohu je bezpečné uložit kamkoliv.
Soubor `server.secret` patří k záloze (bez něj se změní falešné soli pro neexistující účty).

Pozor: když uživatel zapomene heslo i **klíč pro obnovení**, jeho data nejde obnovit ani ze zálohy serveru.

## Testy

```bash
pip install -e .[dev]
pytest
```
