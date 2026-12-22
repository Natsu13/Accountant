"""Příkazová řádka: python -m accountant_server <příkaz>  (nebo `accountant-server <příkaz>`)."""
from __future__ import annotations

import argparse
import pathlib
import sys
import threading
import time

from . import __version__, config, crypto, db, security


def purge(cfg: config.Config) -> int:
    """Smaže tombstony starší než tombstone_days; klienti offline déle dostanou při pullu `reset`."""
    c = db.connect(cfg)
    limit = db.now() - cfg.tombstone_days * 86400
    n = 0
    with db.tx(c):
        for (vid, mx, cnt) in c.execute("SELECT vault_id, MAX(seq), COUNT(*) FROM records WHERE deleted = 1 AND updated < ? "
                                        "GROUP BY vault_id", (limit,)).fetchall():
            c.execute("DELETE FROM records WHERE vault_id = ? AND deleted = 1 AND updated < ?", (vid, limit))
            c.execute("UPDATE vaults SET purged_seq = MAX(purged_seq, ?) WHERE id = ?", (mx, vid))
            n += cnt
        c.execute("DELETE FROM sessions WHERE refresh_exp < ?", (db.now(),))
        c.execute("DELETE FROM login_log WHERE ts < ?", (db.now() - 365 * 86400,))
    c.close()
    return n


def verify(cfg: config.Config) -> int:
    """Ověří, že vše uložené je ve formátu šifrovaného balíčku. Vrací počet problémů."""
    c = db.connect(cfg)
    problems = 0
    recs = 0
    for r in c.execute("SELECT vault_id, collection, uid, data FROM records WHERE data IS NOT NULL"):
        recs += 1
        if not crypto.looks_encrypted(r["data"], crypto.KIND_RECORD):
            problems += 1
            print(f"NEŠIFROVANÝ záznam: {r['vault_id']} {r['collection']}/{r['uid']}")
    wraps = 0
    for r in c.execute("SELECT vault_id, user_id, wrap_password, wrap_recovery FROM members"):
        for name in ("wrap_password", "wrap_recovery"):
            if r[name] is None:
                continue
            wraps += 1
            if not crypto.looks_encrypted(r[name], crypto.KIND_WRAP):
                problems += 1
                print(f"NEŠIFROVANÝ obal klíče: trezor {r['vault_id']} uživatel {r['user_id']} ({name})")
    known = set()
    files = 0
    for r in c.execute("SELECT vault_id, id, size FROM blobs"):
        files += 1
        p = cfg.blob_path / r["vault_id"] / r["id"][:2] / r["id"]
        known.add(p.resolve())
        if not p.exists():
            problems += 1
            print(f"CHYBÍ soubor: {p}")
            continue
        with open(p, "rb") as f:
            head = f.read(crypto.HEADER + crypto.SS_ABYTES)
        if not crypto.looks_encrypted(head, crypto.KIND_FILE) or p.stat().st_size != r["size"]:
            problems += 1
            print(f"NEŠIFROVANÝ nebo poškozený soubor: {p}")
    if cfg.blob_path.exists():
        for p in cfg.blob_path.rglob("*"):
            if p.is_file() and p.resolve() not in known:
                print(f"soubor bez záznamu (lze smazat): {p}")
    c.close()
    print(f"záznamů {recs}, obalů klíčů {wraps}, souborů {files}, problémů {problems}")
    print("OK — vše je šifrované" if problems == 0 else "POZOR — nalezen nešifrovaný nebo poškozený obsah")
    return problems


def serve(cfg: config.Config) -> int:
    import uvicorn
    from . import updater
    from .app import create_app

    local = cfg.host in ("127.0.0.1", "localhost", "::1")
    if not (cfg.tls_cert and cfg.tls_key) and not cfg.trust_proxy and not local:
        print("VAROVÁNÍ: server poslouchá mimo localhost bez HTTPS. Nastav tls_cert/tls_key, "
              "nebo ho dej za reverzní proxy s HTTPS a zapni trust_proxy.", file=sys.stderr)

    def janitor():
        while True:
            try:
                purge(cfg)
            except Exception as e:  # úklid nesmí shodit server
                print("purge selhal:", e, file=sys.stderr)
            time.sleep(86400)

    threading.Thread(target=janitor, daemon=True).start()
    restarting = threading.Event()

    def stop() -> None:
        server.should_exit = True

    def restart() -> None:
        restarting.set()
        stop()

    supervised = updater.supervised()
    server = uvicorn.Server(uvicorn.Config(
        create_app(cfg, restart if supervised else None), host=cfg.host, port=cfg.port, proxy_headers=cfg.trust_proxy,
        forwarded_allow_ips="*" if cfg.trust_proxy else None, timeout_graceful_shutdown=10,
        ssl_certfile=cfg.tls_cert or None, ssl_keyfile=cfg.tls_key or None, workers=1, log_level="info"))

    def ready() -> None:
        while not server.started:
            time.sleep(0.2)
        updater.child_ready(cfg)

    if supervised:
        threading.Thread(target=ready, daemon=True).start()
        updater.exit_with_parent(stop)
    server.run()
    if restarting.is_set():
        return updater.RESTART
    return 0 if server.started else 1


def main(argv: list[str] | None = None) -> int:
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8")  # čeština i ve Windows konzoli
        except (AttributeError, ValueError):
            pass
    ap = argparse.ArgumentParser(prog="accountant-server", description=f"Accountant server {__version__}")
    ap.add_argument("-c", "--config", help="cesta ke konfiguraci TOML (jinak ACCOUNTANT_CONFIG)")
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("serve", help="spustí server")
    p = sub.add_parser("init-config", help="vytvoří vzorový konfigurační soubor")
    p.add_argument("path", nargs="?", default="accountant.toml")
    sub.add_parser("verify", help="ověří, že všechna uložená data jsou šifrovaná")
    sub.add_parser("purge", help="smaže staré tombstony a prošlé relace")

    u = sub.add_parser("users", help="správa uživatelů").add_subparsers(dest="ucmd", required=True)
    u.add_parser("list")
    for name in ("block", "unblock", "delete", "admin"):
        x = u.add_parser(name)
        x.add_argument("email")
    x = u.add_parser("quota")
    x.add_argument("email")
    x.add_argument("mb", type=int, help="0 = bez limitu, -1 = výchozí z konfigurace")

    i = sub.add_parser("invite", help="pozvánky (režim multi, registration = invite)").add_subparsers(dest="icmd", required=True)
    x = i.add_parser("create")
    x.add_argument("--days", type=int, default=7)
    x.add_argument("--note", default="")
    i.add_parser("list")

    a = ap.parse_args(argv)
    if a.cmd == "init-config":
        path = pathlib.Path(a.path)
        if path.exists():
            print(f"{path} už existuje", file=sys.stderr)
            return 1
        path.write_text(config.EXAMPLE, encoding="utf-8")
        print(f"vytvořeno {path}")
        return 0

    cfg = config.load(a.config)
    if a.cmd == "serve":
        from . import updater
        if cfg.update_key.strip() and not updater.supervised():
            return updater.supervise(cfg, sys.argv[1:] if argv is None else argv)
        db.init(cfg)
        return serve(cfg)
    db.init(cfg)
    if a.cmd == "verify":
        return 1 if verify(cfg) else 0
    if a.cmd == "purge":
        print(f"smazáno tombstonů: {purge(cfg)}")
        return 0

    c = db.connect(cfg)
    if a.cmd == "users":
        if a.ucmd == "list":
            for r in c.execute("SELECT u.id, u.email, u.is_admin, u.blocked, u.totp_enabled, u.quota_mb, "
                               "COALESCE(SUM(v.used_bytes), 0) AS used FROM users u "
                               "LEFT JOIN members m ON m.user_id = u.id AND m.role = 'owner' "
                               "LEFT JOIN vaults v ON v.id = m.vault_id GROUP BY u.id ORDER BY u.id"):
                flags = ("admin " if r["is_admin"] else "") + ("BLOK " if r["blocked"] else "") + ("2FA" if r["totp_enabled"] else "")
                quota = "výchozí" if r["quota_mb"] is None else (f"{r['quota_mb']} MB" if r["quota_mb"] else "bez limitu")
                print(f"{r['id']:>4}  {r['email']:<40} {r['used'] / 1048576:8.1f} MB  kvóta {quota:<10} {flags}")
            return 0
        user = c.execute("SELECT id FROM users WHERE email = ?", (a.email,)).fetchone()
        if user is None:
            print("uživatel neexistuje", file=sys.stderr)
            return 1
        if a.ucmd in ("block", "unblock"):
            c.execute("UPDATE users SET blocked = ? WHERE id = ?", (int(a.ucmd == "block"), user["id"]))
            if a.ucmd == "block":
                c.execute("DELETE FROM sessions WHERE user_id = ?", (user["id"],))
        elif a.ucmd == "admin":
            c.execute("UPDATE users SET is_admin = 1 WHERE id = ?", (user["id"],))
        elif a.ucmd == "quota":
            c.execute("UPDATE users SET quota_mb = ? WHERE id = ?", (None if a.mb < 0 else a.mb, user["id"]))
        elif a.ucmd == "delete":
            from .app import delete_user
            if input(f"Opravdu nevratně smazat {a.email} včetně všech dat? Napiš 'ano': ").strip() != "ano":
                print("zrušeno")
                return 1
            delete_user(cfg, c, user["id"])
        print("hotovo")
        return 0
    if a.cmd == "invite":
        if a.icmd == "create":
            code = security.new_token()[:16]
            c.execute("INSERT INTO invites (code_hash, note, created, expires) VALUES (?,?,?,?)",
                      (security.token_hash(code), a.note, db.now(), db.now() + a.days * 86400))
            print(f"pozvánka: {code}  (platí {a.days} dní)")
        else:
            for r in c.execute("SELECT note, created, expires, used_by FROM invites ORDER BY created DESC"):
                state = f"použita (uživatel {r['used_by']})" if r["used_by"] else (
                    "propadlá" if r["expires"] < db.now() else "platná")
                print(f"{time.strftime('%Y-%m-%d', time.localtime(r['created']))}  {state:<24} {r['note']}")
        return 0
    return 1


if __name__ == "__main__":
    sys.exit(main())
