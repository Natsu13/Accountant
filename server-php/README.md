# Accountant server (PHP)

Stejný synchronizační server jako [`server/`](../server/README.md) (Python), jen v PHP pro běžný webhosting
(Apache s `.htaccess`, nginx, cokoli s PHP). Stejné API v1, stejná databáze i složka souborů: data jdou
přesunout z jednoho serveru na druhý zkopírováním složky `data/`.

Server je **šifrovaný sklad**: data se šifrují v aplikaci a v prohlížeči, server vidí jen šifrované balíčky.
Proto PHP nepotřebuje žádnou šifrovací knihovnu (jen `openssl` na ověření podpisu aktualizací).

Nároky: PHP 8.1+ s rozšířeními `pdo_sqlite` a `mbstring` (na hostingu skoro vždy zapnuté), zápis do složky `data/`.

## Zprovoznění na hostingu

1. Nahraj obsah složky `server-php/` na hosting (FTP).
2. Web (doménu nebo subdoménu) nasměruj na složku **`public/`**. Když to hosting neumí (např. WEDOS),
   nahraj celý obsah `server-php/` do kořene domény: `.htaccess` v kořeni pošle všechny požadavky do `public/`,
   takže `src/`, `data/` a `config.php` z webu vidět nejsou.
3. Zkopíruj `config.example.php` jako `config.php` a nastav aspoň `mode` (`single` = jen ty, `multi` = víc lidí).
   Ideálně dej `data_dir` mimo složku viditelnou z webu.
4. Ověř: `https://tvoje-domena/.well-known/accountant` vrátí JSON s `"app":"accountant"`.
5. V aplikaci **Více → Synchronizace → Vlastní server** → adresa → **Nový účet**. První účet je správce serveru.

Bez HTTPS aplikace na internetovou adresu nepřipojíš (heslo se sice neposílá, ale přihlašovací tokeny ano).
Na hostingu bývá certifikát Let's Encrypt zdarma.

**Webová verze:** sestav ji (`cd webapp && npm ci && npm run build`) a obsah `webapp/dist/` nakopíruj do `public/`
(vedle `index.php`). Nebo v `config.php` nastav `web_dir` na složku s webem.

**nginx** místo Apache:

```nginx
root /cesta/server-php/public;
location / { try_files $uri /index.php$is_args$args; }
location ~ ^/(v1|\.well-known)/ { try_files /index.php =404; include fastcgi_params;
    fastcgi_param SCRIPT_FILENAME $document_root/index.php; fastcgi_pass unix:/run/php/php-fpm.sock; }
location = /index.php { include fastcgi_params; fastcgi_param SCRIPT_FILENAME $document_root/index.php;
    fastcgi_pass unix:/run/php/php-fpm.sock; }
client_max_body_size 32m;
```

## Aktualizace

**Ze Správy serveru** (od verze 1.17): na webu **Nastavení → Správa serveru → Aktualizace** přetáhni
`accountant-server-web-<verze>.zip` a potvrď heslem. Server zkontroluje podpis, vymění `src/` a `public/` a stránka se
obnoví. `config.php` a data se nemění. Předchozí verze zůstane v `data/update/previous` a jde vrátit tlačítkem **Vrátit**.
Potřebuje rozšíření PHP `zip` a `openssl` a právo zápisu do složky aplikace; co chybí, správa vypíše.

Přijme se jen balík podepsaný klíčem vydavatele (`update_key`, výchozí je klíč tohoto projektu) a ne starší než běžící
verze; instalaci správce potvrdí heslem. `update_key = ''` aktualizace ze správy vypne. Kdo si server upravuje, vytvoří
si vlastní klíče (`python scripts/pack_server.py keygen`), veřejné části vloží do kódu (kam, vypíše příkaz) a balíky si podepisuje sám.

**Skriptem** (od verze 1.18): ve Správě serveru v části **Aktualizace** (Token pro nasazení) vytvoř token a soubor `deploy-token.txt` ulož
do `~/.accountant-update-keys`. `python scripts/pack_server.py deploy` pak nahraje sestavený balík a počká, až server naběhne.
Token umí jen nainstalovat podepsaný balík a zjistit verzi; jde kdykoli zneplatnit a použití je v logu přihlášení.

**Přes FTP:** nahraj obsah zipu přes stávající soubory; `config.php` a `data/` nemaž. Takhle se nahrává i první verze,
která aktualizace ze správy umí, a tudy se server opraví, kdyby se po aktualizaci nerozběhl.

## Konfigurace

`config.php` (vzor v [`config.example.php`](config.example.php)), každou volbu jde přepsat proměnnou prostředí
`ACCOUNTANT_<NÁZEV>` (např. `ACCOUNTANT_FILES_ENABLED=0`). Volby jsou stejné jako u Python serveru:
`name`, `mode`, `registration`, `data_dir`, `trust_proxy`, `max_upload_mb`, **`files_enabled`**,
`default_quota_mb`, `tombstone_days`, `access_ttl_s`, `refresh_ttl_days`, `web_dir`, `update_key`.

`files_enabled = false` – server synchronizuje jen data, soubory (fotky účtenek, přílohy) nepřijme. Hodí se na
hosting s malým místem. Aplikace i web uživateli při připojení ukážou, že soubory se nesynchronizují.
Správce to může přepnout i ve **Správě serveru** na webu.

Nahrávání velkých souborů omezuje i PHP (`upload_max_filesize`, `post_max_size`); `.htaccess` je zvedá na 32 MB,
kde to hosting dovolí.

## Rozdíly proti Python serveru

- Údržbu (mazání starých smazaných záznamů a prošlých relací) dělá server sám jednou denně při některém požadavku,
  cron není potřeba.
- Omezení pokusů o přihlášení se drží v databázi (PHP nemá paměť mezi požadavky).
- Příkazy `accountant-server verify / purge / invite` jsou jen v Python verzi; nad stejnou složkou `data/` je jde
  spustit i pro PHP server. Pozvánky jde vytvářet ve Správě serveru na webu.
- Kurzovní lístek ČNB pro web se ukládá do `data/cache/`.

## Testy

Testy API Python serveru spuštěné proti PHP serveru (`php -S`):

```bash
cd server
.venv/Scripts/python -m pytest -q ../server-php/tests      # Windows; na Linuxu .venv/bin/python
```

Proměnné `PHP` (cesta k php) a `PHP_ARGS` (výchozí `-d extension=pdo_sqlite`).

Schéma databáze (`src/schema.php`) je vygenerované z Python serveru; po změně schématu ho přegeneruj:

```bash
cd server && .venv/Scripts/python -c "from accountant_server import db; print(db.SCHEMA)"
```

a výstup vlož do `src/schema.php` (tabulka `rate_hits` na konci je jen pro PHP).
