"""HTTP API serveru (verze 1). Server data nikdy nedešifruje — viz docs/sync-design.md a docs/crypto-format.md."""
from __future__ import annotations

import hashlib
import hmac
import json
import os
import re
import sqlite3
import threading

from fastapi.concurrency import run_in_threadpool
from fastapi import Depends, FastAPI, Header, HTTPException, Query, Request, Response
from fastapi.responses import FileResponse, JSONResponse
from pydantic import BaseModel, Field

from . import __version__, crypto, db, security, updater
from .config import Config

CNB_URL = "https://www.cnb.cz/cs/financni-trhy/devizovy-trh/kurzy-devizoveho-trhu/kurzy-devizoveho-trhu/denni_kurz.txt"
CNB_YEAR_URL = "https://www.cnb.cz/cs/financni-trhy/devizovy-trh/kurzy-devizoveho-trhu/kurzy-devizoveho-trhu/rok.txt?rok={year}"

API_VERSION = 1
UUID_RE = re.compile(r"^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
FILE_ID_RE = re.compile(r"^[0-9a-f]{64}$")
COLLECTION_RE = re.compile(r"^[a-z][a-z0-9_]{0,63}$")
MAX_RECORD = 1024 * 1024
MAX_PUSH = 500
RECOVERY_TTL = 15 * 60


class ApiError(HTTPException):
    def __init__(self, status: int, code: str, msg: str = ""):
        super().__init__(status, {"error": code, "message": msg or code})


# ---------- modely ----------

class Kdf(BaseModel):
    alg: str = "argon2id13"
    ops: int = Field(ge=2, le=20)
    mem: int = Field(ge=16 * 1024 * 1024, le=1024 * 1024 * 1024)
    salt: str


class Register(BaseModel):
    email: str = Field(min_length=3, max_length=254)
    authKey: str
    kdf: Kdf
    vaultId: str
    wrapPassword: str
    wrapRecovery: str | None = None
    recoveryAuth: str | None = None
    invite: str | None = None
    device: str = Field(default="?", max_length=100)


class Login(BaseModel):
    email: str
    authKey: str
    totp: str | None = None
    device: str = Field(default="?", max_length=100)


class Prelogin(BaseModel):
    email: str


class Refresh(BaseModel):
    refreshToken: str


class Recover(BaseModel):
    email: str
    recoveryAuth: str
    device: str = Field(default="?", max_length=100)


class VaultWrap(BaseModel):
    vaultId: str
    wrap: str


class PasswordChange(BaseModel):
    authKey: str
    kdf: Kdf
    wraps: list[VaultWrap]
    currentAuthKey: str | None = None


class RecoveryChange(BaseModel):
    recoveryAuth: str
    wraps: list[VaultWrap]


class TotpCode(BaseModel):
    code: str


class DeleteAccount(BaseModel):
    authKey: str


class PushRecord(BaseModel):
    collection: str
    uid: str
    baseSeq: int = 0
    deleted: bool = False
    data: str | None = None


class Push(BaseModel):
    records: list[PushRecord]


class AdminUserChange(BaseModel):
    blocked: bool | None = None
    admin: bool | None = None
    quotaMb: int | None = None      # -1 = výchozí z konfigurace, 0 = bez limitu
    setQuota: bool = False          # quotaMb se použije jen s tímto příznakem


class AdminSettings(BaseModel):
    message: str | None = None      # oznámení pro všechny ("" = žádné)
    messageLevel: str | None = None # info / warn
    registration: str | None = None # jen multi: open / invite / closed
    files: bool | None = None       # nahrávání souborů (účtenky, přílohy)


class TaxYearPut(BaseModel):
    data: dict                      # pravidla roku pro aplikaci a web (TaxYear), server jim nerozumí
    publish: bool = False           # False = jen rozepsané, vidí je správce


class UpdateInstall(BaseModel):
    id: str                         # SHA-256 zkontrolovaného zipu
    authKey: str


class UpdateRollback(BaseModel):
    authKey: str


class DeployTokenCreate(BaseModel):
    authKey: str


class InviteCreate(BaseModel):
    note: str = ""
    days: int = 14


# ---------- pomocné ----------

def b64(text: str | None, length: int | None = None, what: str = "value") -> bytes:
    try:
        raw = crypto.b64d(text or "")
    except Exception:
        raise ApiError(400, "bad_request", f"{what}: neplatné base64url")
    if length is not None and len(raw) != length:
        raise ApiError(400, "bad_request", f"{what}: čekám {length} B")
    return raw


def wrap_bytes(text: str | None, what: str) -> bytes:
    raw = b64(text, what=what)
    if not crypto.looks_encrypted(raw, crypto.KIND_WRAP):
        raise ApiError(400, "not_encrypted", f"{what} není šifrovaný obal klíče")
    return raw


def create_app(cfg: Config, restart=None) -> FastAPI:
    """[restart] = jak server po aktualizaci spustit znovu (updater.supervise); None = aktualizace ze správy nejdou."""
    db.init(cfg)
    secret = cfg.secret()
    cfg.blob_path.mkdir(parents=True, exist_ok=True)
    local = threading.local()
    login_ip = security.RateLimiter(30, 60)
    login_email = security.RateLimiter(10, 60)
    prelogin_ip = security.RateLimiter(60, 60)

    app = FastAPI(title="Accountant server", version=__version__, docs_url="/v1/docs", openapi_url="/v1/openapi.json",
                  redoc_url=None)

    def con() -> sqlite3.Connection:
        c = getattr(local, "con", None)
        if c is None:
            c = local.con = db.connect(cfg)
        return c

    def client_ip(req: Request) -> str:
        if cfg.trust_proxy and (fwd := req.headers.get("x-forwarded-for")):
            return fwd.split(",")[0].strip()
        return req.client.host if req.client else "?"

    def log(user_id, req: Request, ok: bool, kind: str) -> None:
        con().execute("INSERT INTO login_log (user_id, ts, ip, ok, kind) VALUES (?,?,?,?,?)",
                      (user_id, db.now(), client_ip(req), int(ok), kind))

    def quota_bytes(user: sqlite3.Row) -> int:
        mb = user["quota_mb"] if user["quota_mb"] is not None else cfg.default_quota_mb
        return mb * 1024 * 1024 if mb else 0

    def issue(user_id: int, device: str, req: Request, scope: str = "full") -> dict:
        access, refresh = security.new_token(), security.new_token()
        t = db.now()
        ttl = cfg.access_ttl_s if scope == "full" else RECOVERY_TTL
        refresh_exp = t + cfg.refresh_ttl_days * 86400 if scope == "full" else t + RECOVERY_TTL
        cur = con().execute(
            "INSERT INTO sessions (user_id, device, access_hash, access_exp, refresh_hash, refresh_exp, scope, created,"
            " last_seen, ip) VALUES (?,?,?,?,?,?,?,?,?,?)",
            (user_id, device, security.token_hash(access), t + ttl, security.token_hash(refresh), refresh_exp, scope,
             t, t, client_ip(req)))
        out = {"accessToken": access, "expiresIn": ttl, "sessionId": cur.lastrowid, "scope": scope}
        if scope == "full":
            out["refreshToken"] = refresh
        return out

    def vaults_of(user_id: int) -> list[dict]:
        rows = con().execute(
            "SELECT m.vault_id, m.role, m.wrap_password, m.wrap_recovery, v.seq, v.used_bytes FROM members m "
            "JOIN vaults v ON v.id = m.vault_id WHERE m.user_id = ?", (user_id,)).fetchall()
        return [{"id": r["vault_id"], "role": r["role"], "wrapPassword": crypto.b64e(r["wrap_password"]),
                 "wrapRecovery": crypto.b64e(r["wrap_recovery"]) if r["wrap_recovery"] else None,
                 "seq": r["seq"], "usedBytes": r["used_bytes"]} for r in rows]

    # ---------- přihlášený uživatel ----------

    class Auth:
        def __init__(self, scopes: tuple[str, ...] = ("full",)):
            self.scopes = scopes

        def __call__(self, authorization: str | None = Header(default=None)) -> sqlite3.Row:
            if not authorization or not authorization.lower().startswith("bearer "):
                raise ApiError(401, "unauthorized")
            row = con().execute(
                "SELECT s.id AS session_id, s.scope, u.* FROM sessions s JOIN users u ON u.id = s.user_id "
                "WHERE s.access_hash = ? AND s.access_exp > ?",
                (security.token_hash(authorization[7:].strip()), db.now())).fetchone()
            if row is None:
                raise ApiError(401, "unauthorized")
            if row["blocked"]:
                raise ApiError(403, "blocked")
            if row["scope"] not in self.scopes:
                raise ApiError(403, "forbidden", "relace pro obnovu smí jen změnit heslo")
            con().execute("UPDATE sessions SET last_seen = ? WHERE id = ?", (db.now(), row["session_id"]))
            return row

    auth = Auth()
    auth_or_recovery = Auth(("full", "recovery"))

    def member(vault_id: str, user: sqlite3.Row = Depends(auth)) -> sqlite3.Row:
        row = con().execute("SELECT v.*, m.role FROM vaults v JOIN members m ON m.vault_id = v.id "
                            "WHERE v.id = ? AND m.user_id = ?", (vault_id, user["id"])).fetchone()
        if row is None:
            raise ApiError(404, "vault_not_found")
        return row

    def vault_quota(vault_id: str) -> int:
        owner = con().execute("SELECT u.* FROM members m JOIN users u ON u.id = m.user_id WHERE m.vault_id = ? "
                              "AND m.role = 'owner'", (vault_id,)).fetchone()
        return quota_bytes(owner) if owner else 0

    # ---------- informace o serveru ----------

    started = db.now()

    def setting(key: str, default: str = "") -> str:
        r = con().execute("SELECT value FROM server_settings WHERE key = ?", (key,)).fetchone()
        return r["value"] if r else default

    def registration_state() -> str:
        if cfg.mode == "single":
            has = con().execute("SELECT 1 FROM users LIMIT 1").fetchone()
            return "closed" if has else "open"
        return setting("registration", cfg.registration)

    def files_enabled() -> bool:
        return setting("files", "1" if cfg.files_enabled else "0") == "1"

    @app.get("/.well-known/accountant")
    def well_known(req: Request):
        https = req.url.scheme == "https" or (cfg.trust_proxy and req.headers.get("x-forwarded-proto") == "https")
        return {"app": "accountant", "api": API_VERSION, "version": __version__, "name": cfg.name, "mode": cfg.mode,
                "registration": registration_state(), "tls": https, "formats": [1],
                "minAppVersion": cfg.min_app_version, "maxUploadMb": cfg.max_upload_mb,
                "defaultQuotaMb": cfg.default_quota_mb, "webClients": cfg.web_clients,
                "message": setting("message") or None, "messageLevel": setting("messageLevel", "info"),
                "files": files_enabled()}

    # Kurzovní lístek ČNB pro webovou verzi (prohlížeč ho kvůli CORS nestáhne sám). Jen přihlášení, cache 30 min.
    rates_cache: dict = {"t": 0.0, "body": b""}
    rates_lock = threading.Lock()

    @app.get("/v1/rates/cnb")
    def cnb_rates(user=Depends(auth)):
        import time
        import urllib.request
        with rates_lock:
            if time.time() - rates_cache["t"] > 1800 or not rates_cache["body"]:
                try:
                    with urllib.request.urlopen(CNB_URL, timeout=10) as r:
                        body = r.read(200_000)
                    if b"|" not in body:
                        raise ValueError("neplatný lístek")
                    rates_cache.update(t=time.time(), body=body)
                except Exception:
                    if not rates_cache["body"]:
                        raise ApiError(502, "rates_unavailable", "ČNB není dostupná")
            return Response(rates_cache["body"], media_type="text/plain; charset=utf-8")

    # Roční historie kurzů ČNB (vývoj kurzu na webu). Uplynulé roky se nemění, letošní se drží 6 h.
    year_cache: dict[int, tuple[float, bytes]] = {}

    @app.get("/v1/rates/cnb/{year}")
    def cnb_year(year: int, user=Depends(auth)):
        import datetime
        import time
        import urllib.request
        now = datetime.date.today().year
        if year < 1991 or year > now:
            raise ApiError(400, "bad_request", "neplatný rok")
        with rates_lock:
            t, body = year_cache.get(year, (0.0, b""))
            if not body or (year == now and time.time() - t > 6 * 3600):
                try:
                    with urllib.request.urlopen(CNB_YEAR_URL.format(year=year), timeout=15) as r:
                        fresh = r.read(2_000_000)
                    if not fresh.startswith(b"Datum|"):
                        raise ValueError("neplatný soubor")
                    year_cache[year] = (time.time(), fresh)
                    body = fresh
                except Exception:
                    if not body:
                        raise ApiError(502, "rates_unavailable", "ČNB není dostupná")
            return Response(body, media_type="text/plain; charset=utf-8")

    # Ověření DIČ ve VIES pro web (služba EU nepovoluje CORS). Jen přihlášení, odpověď VIES beze změny.
    @app.get("/v1/vies/{cc}/{number}")
    def vies(cc: str, number: str, user=Depends(auth)):
        import re
        import urllib.error
        import urllib.request
        if not re.fullmatch(r"[A-Z]{2}", cc) or not re.fullmatch(r"[0-9A-Z+*]{2,14}", number):
            raise ApiError(400, "bad_request", "neplatné DIČ")
        url = f"https://ec.europa.eu/taxation_customs/vies/rest-api/ms/{cc}/vat/{number}"
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"Accept": "application/json"}), timeout=15) as r:
                body = r.read(100_000)
        except Exception:
            raise ApiError(502, "vies_unavailable", "VIES není dostupný")
        return Response(body, media_type="application/json")

    # Pravidla pro daně podle roků (částky, vzorce, šablony souborů): píše je správce na webu, čtou všichni přihlášení.
    def tax_years() -> list[tuple[int, dict]]:
        rows = con().execute("SELECT key, value FROM server_settings WHERE key LIKE 'taxYear.%' ORDER BY key").fetchall()
        return [(int(r["key"][8:]), json.loads(r["value"])) for r in rows]

    @app.get("/v1/tax-years")
    def tax_years_published(user=Depends(auth)):
        return {"years": [{"year": y, "data": v["data"]} for y, v in tax_years() if v["data"] is not None]}

    @app.get("/v1/health")
    def health():
        con().execute("SELECT 1")
        return {"ok": True}

    # ---------- administrace (jen admin; obsah dat je šifrovaný, admin vidí jen čísla) ----------

    def admin(user=Depends(auth)) -> sqlite3.Row:
        if not user["is_admin"]:
            raise ApiError(403, "forbidden", "jen pro správce serveru")
        return user

    def dir_size(p) -> int:
        total = 0
        for root, _, files in os.walk(p):
            for f in files:
                try:
                    total += os.path.getsize(os.path.join(root, f))
                except OSError:
                    pass
        return total

    @app.get("/v1/admin/overview")
    def admin_overview(user=Depends(admin)):
        import platform
        import shutil
        c = con()
        one = lambda q, *a: c.execute(q, a).fetchone()[0]
        dbsize = sum(os.path.getsize(p) for p in (str(cfg.db_path), str(cfg.db_path) + "-wal") if os.path.exists(p))
        disk = shutil.disk_usage(cfg.data_path)
        day = db.now() - 86400
        return {
            "name": cfg.name, "version": __version__, "api": API_VERSION, "mode": cfg.mode,
            "registration": registration_state(), "registrationConfig": cfg.registration,
            "started": started, "now": db.now(), "python": platform.python_version(), "os": platform.platform(terse=True),
            "dataDir": str(cfg.data_path.resolve()), "dbBytes": dbsize, "blobBytes": dir_size(cfg.blob_path),
            "diskFree": disk.free, "diskTotal": disk.total,
            "defaultQuotaMb": cfg.default_quota_mb, "maxUploadMb": cfg.max_upload_mb,
            "users": one("SELECT COUNT(*) FROM users"), "blockedUsers": one("SELECT COUNT(*) FROM users WHERE blocked = 1"),
            "vaults": one("SELECT COUNT(*) FROM vaults"), "usedBytes": one("SELECT COALESCE(SUM(used_bytes), 0) FROM vaults"),
            "records": one("SELECT COUNT(*) FROM records WHERE deleted = 0"), "blobs": one("SELECT COUNT(*) FROM blobs"),
            "sessions": one("SELECT COUNT(*) FROM sessions WHERE refresh_exp > ?", db.now()),
            "activeUsers24h": one("SELECT COUNT(DISTINCT user_id) FROM sessions WHERE last_seen > ?", day),
            "failedLogins24h": one("SELECT COUNT(*) FROM login_log WHERE ok = 0 AND ts > ?", day),
            "invitesOpen": one("SELECT COUNT(*) FROM invites WHERE used_by IS NULL AND expires > ?", db.now()),
            "message": setting("message"), "messageLevel": setting("messageLevel", "info"),
            "files": files_enabled(), "filesConfig": cfg.files_enabled,
        }

    @app.get("/v1/admin/users")
    def admin_users(user=Depends(admin)):
        rows = con().execute(
            "SELECT u.id, u.email, u.is_admin, u.blocked, u.totp_enabled, u.quota_mb, u.created, "
            "(SELECT COALESCE(SUM(v.used_bytes), 0) FROM members m JOIN vaults v ON v.id = m.vault_id "
            " WHERE m.user_id = u.id AND m.role = 'owner') AS used, "
            "(SELECT COUNT(*) FROM records r JOIN members m ON m.vault_id = r.vault_id "
            " WHERE m.user_id = u.id AND m.role = 'owner' AND r.deleted = 0) AS records, "
            "(SELECT COUNT(*) FROM blobs b JOIN members m ON m.vault_id = b.vault_id "
            " WHERE m.user_id = u.id AND m.role = 'owner') AS blobs, "
            "(SELECT MAX(last_seen) FROM sessions s WHERE s.user_id = u.id) AS last_seen, "
            "(SELECT COUNT(*) FROM sessions s WHERE s.user_id = u.id AND s.refresh_exp > ?) AS sessions, "
            "(SELECT MAX(ts) FROM login_log l WHERE l.user_id = u.id AND l.ok = 1) AS last_login "
            "FROM users u ORDER BY u.id", (db.now(),)).fetchall()
        return {"users": [{
            "id": r["id"], "email": r["email"], "admin": bool(r["is_admin"]), "blocked": bool(r["blocked"]),
            "totp": bool(r["totp_enabled"]), "quotaMb": r["quota_mb"], "quotaBytes": quota_bytes(r),
            "usedBytes": r["used"], "records": r["records"], "blobs": r["blobs"], "created": r["created"],
            "lastSeen": r["last_seen"], "lastLogin": r["last_login"], "sessions": r["sessions"],
            "me": r["id"] == user["id"]} for r in rows]}

    @app.put("/v1/admin/users/{user_id}")
    def admin_user_change(user_id: int, body: AdminUserChange, user=Depends(admin)):
        c = con()
        if c.execute("SELECT 1 FROM users WHERE id = ?", (user_id,)).fetchone() is None:
            raise ApiError(404, "not_found")
        if user_id == user["id"] and (body.blocked or body.admin is False):
            raise ApiError(400, "bad_request", "sám sebe zablokovat ani odebrat si správu nejde")
        with db.tx(c):
            if body.blocked is not None:
                c.execute("UPDATE users SET blocked = ? WHERE id = ?", (int(body.blocked), user_id))
                if body.blocked:
                    c.execute("DELETE FROM sessions WHERE user_id = ?", (user_id,))
            if body.admin is not None:
                c.execute("UPDATE users SET is_admin = ? WHERE id = ?", (int(body.admin), user_id))
            if body.setQuota:
                q = body.quotaMb
                if q is not None and q < -1:
                    raise ApiError(400, "bad_request", "kvóta: -1 = výchozí, 0 = bez limitu, jinak MB")
                c.execute("UPDATE users SET quota_mb = ? WHERE id = ?", (None if q is None or q == -1 else q, user_id))
        return {"ok": True}

    @app.delete("/v1/admin/users/{user_id}/sessions")
    def admin_logout_user(user_id: int, user=Depends(admin)):
        con().execute("DELETE FROM sessions WHERE user_id = ? AND id != ?", (user_id, user["session_id"]))
        return {"ok": True}

    @app.delete("/v1/admin/users/{user_id}")
    def admin_delete_user(user_id: int, user=Depends(admin)):
        if user_id == user["id"]:
            raise ApiError(400, "bad_request", "vlastní účet smaž v nastavení účtu")
        if con().execute("SELECT 1 FROM users WHERE id = ?", (user_id,)).fetchone() is None:
            raise ApiError(404, "not_found")
        delete_user(cfg, con(), user_id)
        return {"ok": True}

    @app.put("/v1/admin/settings")
    def admin_settings(body: AdminSettings, user=Depends(admin)):
        c = con()
        put = lambda k, v: c.execute("INSERT INTO server_settings (key, value) VALUES (?,?) "
                                     "ON CONFLICT(key) DO UPDATE SET value = excluded.value", (k, v))
        if body.message is not None:
            if len(body.message) > 1000:
                raise ApiError(400, "bad_request", "oznámení může mít nejvýš 1000 znaků")
            put("message", body.message.strip())
        if body.messageLevel is not None:
            if body.messageLevel not in ("info", "warn"):
                raise ApiError(400, "bad_request", "messageLevel: info / warn")
            put("messageLevel", body.messageLevel)
        if body.registration is not None:
            if cfg.mode != "multi":
                raise ApiError(400, "bad_request", "registraci jde měnit jen v režimu multi")
            if body.registration not in ("open", "invite", "closed"):
                raise ApiError(400, "bad_request", "registration: open / invite / closed")
            put("registration", body.registration)
        if body.files is not None:
            put("files", "1" if body.files else "0")
        return {"ok": True}

    MAX_TAX_YEAR = 1024 * 1024

    def tax_year_key(year: int) -> str:
        if not 2026 <= year <= 2100:
            raise ApiError(400, "bad_request", "rok 2026 až 2100")
        return f"taxYear.{year}"

    @app.get("/v1/admin/tax-years")
    def admin_tax_years(user=Depends(admin)):
        return {"years": [{"year": y, **v} for y, v in tax_years()]}

    @app.put("/v1/admin/tax-years/{year}")
    def admin_tax_year_put(year: int, body: TaxYearPut, user=Depends(admin)):
        key = tax_year_key(year)
        old = json.loads(setting(key) or "{}")
        value = json.dumps({"data": body.data if body.publish else old.get("data"), "draft": None if body.publish else body.data,
                            "updated": db.now()}, ensure_ascii=False)
        if len(value.encode()) > 2 * MAX_TAX_YEAR:
            raise ApiError(413, "too_large", "pravidla roku jsou moc velká")
        con().execute("INSERT INTO server_settings (key, value) VALUES (?,?) ON CONFLICT(key) DO UPDATE SET value = excluded.value", (key, value))
        return {"ok": True}

    @app.delete("/v1/admin/tax-years/{year}")
    def admin_tax_year_delete(year: int, user=Depends(admin)):
        con().execute("DELETE FROM server_settings WHERE key = ?", (tax_year_key(year),))
        return {"ok": True}

    # Aktualizace serveru a webu podepsaným zipem (updater.py)
    upd = updater.Updater(cfg, restart)

    def update_call(fn, *args) -> dict:
        try:
            return fn(*args)
        except updater.UpdateError as e:
            raise ApiError(e.status, e.code, e.msg)

    def confirm_password(user: sqlite3.Row, auth_key: str, req: Request) -> None:
        """Ukradená relace nestačí: instalace mění program serveru, proto znovu heslo."""
        if not login_ip.allow(client_ip(req)) or not login_email.allow(user["email"].lower()):
            raise ApiError(429, "rate_limited")
        ok = security.equal(security.sha256(b64(auth_key, 32, "authKey")), user["auth_hash"])
        log(user["id"], req, ok, "update")
        if not ok:
            raise ApiError(403, "bad_password", "Heslo nesedí.")

    @app.get("/v1/admin/update")
    def update_status(user=Depends(admin)):
        t = deploy_token()
        return {**update_call(upd.status), "deploy": {"created": t["created"], "lastUsed": t["lastUsed"]} if t else None}

    async def zip_body(req: Request) -> bytes:
        data = bytearray()
        async for chunk in req.stream():
            data += chunk
            if len(data) > updater.MAX_ZIP:
                raise ApiError(413, "too_large", "Balík je moc velký.")
        return bytes(data)

    @app.post("/v1/admin/update/check")
    async def update_check(req: Request, user=Depends(admin)):
        return await run_in_threadpool(update_call, upd.stage, await zip_body(req))

    @app.post("/v1/admin/update/install")
    def update_install(body: UpdateInstall, req: Request, user=Depends(admin)):
        confirm_password(user, body.authKey, req)
        return update_call(upd.install, body.id)

    @app.post("/v1/admin/update/rollback")
    def update_rollback(body: UpdateRollback, req: Request, user=Depends(admin)):
        confirm_password(user, body.authKey, req)
        return update_call(upd.rollback)

    # Token pro nasazení ze skriptu (scripts/pack_server.py deploy): umí jen zjistit verzi a nainstalovat podepsaný balík.
    # Uložený je jen hash; platí, dokud je jeho autor správce.
    def deploy_token() -> dict | None:
        raw = setting("deployToken")
        return json.loads(raw) if raw else None

    def save_deploy_token(t: dict | None) -> None:
        con().execute("INSERT INTO server_settings (key, value) VALUES ('deployToken',?) "
                      "ON CONFLICT(key) DO UPDATE SET value = excluded.value", (json.dumps(t) if t else "",))

    @app.post("/v1/admin/deploy-token")
    def deploy_token_create(body: DeployTokenCreate, req: Request, user=Depends(admin)):
        confirm_password(user, body.authKey, req)
        token = "adt_" + security.new_token()
        save_deploy_token({"hash": security.token_hash(token).hex(), "user": user["id"], "created": db.now(), "lastUsed": None})
        return {"token": token}

    @app.delete("/v1/admin/deploy-token")
    def deploy_token_delete(user=Depends(admin)):
        save_deploy_token(None)
        return {"ok": True}

    def deployer(req: Request, authorization: str | None = Header(default=None)) -> dict:
        t = deploy_token()
        given = authorization[7:].strip() if authorization and authorization.lower().startswith("bearer ") else ""
        if t and given and security.equal(security.token_hash(given).hex().encode(), t["hash"].encode()):
            if con().execute("SELECT 1 FROM users WHERE id = ? AND is_admin = 1 AND blocked = 0", (t["user"],)).fetchone():
                return t
        if not login_ip.allow(client_ip(req)):
            raise ApiError(429, "rate_limited")
        raise ApiError(401, "unauthorized", "Token pro nasazení neplatí.")

    @app.get("/v1/deploy")
    def deploy_status(token=Depends(deployer)):
        s = update_call(upd.status)
        return {k: s[k] for k in ("target", "version", "problems", "failed")}

    @app.post("/v1/deploy")
    async def deploy(req: Request, token=Depends(deployer)):
        data = await zip_body(req)

        def run() -> dict:
            ok = False
            try:
                out = update_call(lambda: upd.install(upd.stage(data)["id"]))
                ok = True
                return out
            finally:
                save_deploy_token({**token, "lastUsed": db.now()})
                log(token["user"], req, ok, "deploy")
        return await run_in_threadpool(run)

    @app.get("/v1/admin/invites")
    def admin_invites(user=Depends(admin)):
        rows = con().execute("SELECT rowid AS id, note, created, expires, used_by, "
                             "(SELECT email FROM users WHERE id = used_by) AS used_email FROM invites ORDER BY created DESC")
        return {"invites": [{"id": r["id"], "note": r["note"], "created": r["created"], "expires": r["expires"],
                             "usedBy": r["used_email"] or (r["used_by"] and f"#{r['used_by']}")} for r in rows]}

    @app.post("/v1/admin/invites")
    def admin_invite_create(body: InviteCreate, user=Depends(admin)):
        if not 1 <= body.days <= 365:
            raise ApiError(400, "bad_request", "platnost 1–365 dní")
        code = security.new_token()[:16]
        con().execute("INSERT INTO invites (code_hash, note, created, expires) VALUES (?,?,?,?)",
                      (security.token_hash(code), body.note.strip()[:200], db.now(), db.now() + body.days * 86400))
        return {"code": code, "expires": db.now() + body.days * 86400}

    @app.delete("/v1/admin/invites/{invite_id}")
    def admin_invite_delete(invite_id: int, user=Depends(admin)):
        con().execute("DELETE FROM invites WHERE rowid = ? AND used_by IS NULL", (invite_id,))
        return {"ok": True}

    @app.get("/v1/admin/logins")
    def admin_logins(user=Depends(admin), limit: int = Query(100, ge=1, le=500)):
        rows = con().execute("SELECT l.ts, l.ip, l.ok, l.kind, u.email FROM login_log l LEFT JOIN users u ON u.id = l.user_id "
                             "ORDER BY l.ts DESC LIMIT ?", (limit,))
        return {"logins": [dict(r) for r in rows]}

    # ---------- účet ----------

    @app.post("/v1/auth/prelogin")
    def prelogin(body: Prelogin, req: Request):
        if not prelogin_ip.allow(client_ip(req)):
            raise ApiError(429, "rate_limited")
        row = con().execute("SELECT kdf FROM users WHERE email = ?", (body.email.strip(),)).fetchone()
        if row:
            return {"kdf": json.loads(row["kdf"])}
        # neexistující účet: stálá falešná sůl, aby nešlo zjistit, kdo má účet
        fake = hmac.new(secret, body.email.strip().lower().encode(), hashlib.sha256).digest()[:16]
        return {"kdf": {"alg": "argon2id13", "ops": crypto.OPS_DEFAULT, "mem": crypto.MEM_DEFAULT,
                        "salt": crypto.b64e(fake)}}

    @app.post("/v1/auth/register")
    def register(body: Register, req: Request):
        if not login_ip.allow(client_ip(req)):
            raise ApiError(429, "rate_limited")
        state = registration_state()
        if state == "closed":
            raise ApiError(403, "registration_closed")
        email = body.email.strip()
        if "@" not in email:
            raise ApiError(400, "bad_request", "neplatný e-mail")
        if not UUID_RE.match(body.vaultId):
            raise ApiError(400, "bad_request", "vaultId musí být UUID (malá písmena)")
        if body.kdf.alg != "argon2id13":
            raise ApiError(400, "bad_request", "nepodporovaný kdf")
        b64(body.kdf.salt, 16, "kdf.salt")
        auth_key = b64(body.authKey, 32, "authKey")
        wrap_p = wrap_bytes(body.wrapPassword, "wrapPassword")
        wrap_r = wrap_bytes(body.wrapRecovery, "wrapRecovery") if body.wrapRecovery else None
        rec_hash = security.sha256(b64(body.recoveryAuth, 32, "recoveryAuth")) if body.recoveryAuth else None
        if (wrap_r is None) != (rec_hash is None):
            raise ApiError(400, "bad_request", "wrapRecovery a recoveryAuth patří k sobě")
        c = con()
        with db.tx(c):
            invite_hash = None
            if cfg.mode == "multi" and registration_state() == "invite":
                invite_hash = security.token_hash((body.invite or "").strip())
                inv = c.execute("SELECT * FROM invites WHERE code_hash = ? AND used_by IS NULL AND expires > ?",
                                (invite_hash, db.now())).fetchone()
                if inv is None:
                    raise ApiError(403, "invite_required")
            if cfg.mode == "single" and c.execute("SELECT 1 FROM users").fetchone():
                raise ApiError(403, "registration_closed")
            if c.execute("SELECT 1 FROM users WHERE email = ?", (email,)).fetchone():
                raise ApiError(409, "email_taken")
            if c.execute("SELECT 1 FROM vaults WHERE id = ?", (body.vaultId,)).fetchone():
                raise ApiError(409, "vault_exists")
            first = c.execute("SELECT 1 FROM users").fetchone() is None
            cur = c.execute("INSERT INTO users (email, auth_hash, kdf, recovery_hash, is_admin, created) "
                            "VALUES (?,?,?,?,?,?)",
                            (email, security.sha256(auth_key), body.kdf.model_dump_json(), rec_hash, int(first),
                             db.now()))
            uid = cur.lastrowid
            c.execute("INSERT INTO vaults (id, created) VALUES (?,?)", (body.vaultId, db.now()))
            c.execute("INSERT INTO members (vault_id, user_id, role, wrap_password, wrap_recovery) VALUES (?,?,?,?,?)",
                      (body.vaultId, uid, "owner", wrap_p, wrap_r))
            if invite_hash:
                c.execute("UPDATE invites SET used_by = ? WHERE code_hash = ?", (uid, invite_hash))
            log(uid, req, True, "register")
            tokens = issue(uid, body.device, req)
        return {**tokens, "vaults": vaults_of(uid)}

    @app.post("/v1/auth/login")
    def login(body: Login, req: Request):
        email = body.email.strip()
        if not login_ip.allow(client_ip(req)) or not login_email.allow(email.lower()):
            raise ApiError(429, "rate_limited")
        user = con().execute("SELECT * FROM users WHERE email = ?", (email,)).fetchone()
        auth_key = b64(body.authKey, 32, "authKey")
        if user is None or not security.equal(security.sha256(auth_key), user["auth_hash"]):
            log(user["id"] if user else None, req, False, "login")
            raise ApiError(401, "bad_credentials")
        if user["blocked"]:
            raise ApiError(403, "blocked")
        if user["totp_enabled"]:
            if not body.totp:
                raise ApiError(401, "totp_required")
            if not security.totp_verify(user["totp_secret"], body.totp):
                log(user["id"], req, False, "totp")
                raise ApiError(401, "bad_totp")
        log(user["id"], req, True, "login")
        return {**issue(user["id"], body.device, req), "vaults": vaults_of(user["id"])}

    @app.post("/v1/auth/refresh")
    def refresh(body: Refresh, req: Request):
        c = con()
        with db.tx(c):
            s = c.execute("SELECT s.*, u.blocked FROM sessions s JOIN users u ON u.id = s.user_id "
                          "WHERE s.refresh_hash = ? AND s.refresh_exp > ? AND s.scope = 'full'",
                          (security.token_hash(body.refreshToken), db.now())).fetchone()
            if s is None or s["blocked"]:
                raise ApiError(401, "unauthorized")
            access, refresh_t = security.new_token(), security.new_token()
            t = db.now()
            c.execute("UPDATE sessions SET access_hash = ?, access_exp = ?, refresh_hash = ?, refresh_exp = ?, "
                      "last_seen = ?, ip = ? WHERE id = ?",
                      (security.token_hash(access), t + cfg.access_ttl_s, security.token_hash(refresh_t),
                       t + cfg.refresh_ttl_days * 86400, t, client_ip(req), s["id"]))
        return {"accessToken": access, "refreshToken": refresh_t, "expiresIn": cfg.access_ttl_s, "sessionId": s["id"],
                "scope": "full"}

    @app.post("/v1/auth/logout")
    def logout(user=Depends(auth_or_recovery)):
        con().execute("DELETE FROM sessions WHERE id = ?", (user["session_id"],))
        return {"ok": True}

    @app.post("/v1/auth/recover")
    def recover(body: Recover, req: Request):
        email = body.email.strip()
        if not login_ip.allow(client_ip(req)) or not login_email.allow(email.lower()):
            raise ApiError(429, "rate_limited")
        user = con().execute("SELECT * FROM users WHERE email = ?", (email,)).fetchone()
        proof = security.sha256(b64(body.recoveryAuth, 32, "recoveryAuth"))
        if user is None or not user["recovery_hash"] or not security.equal(proof, user["recovery_hash"]):
            log(user["id"] if user else None, req, False, "recover")
            raise ApiError(401, "bad_credentials")
        if user["blocked"]:
            raise ApiError(403, "blocked")
        log(user["id"], req, True, "recover")
        return {**issue(user["id"], body.device, req, scope="recovery"), "vaults": vaults_of(user["id"])}

    @app.get("/v1/account")
    def account(user=Depends(auth)):
        return {"email": user["email"], "isAdmin": bool(user["is_admin"]), "totp": bool(user["totp_enabled"]),
                "kdf": json.loads(user["kdf"]), "quotaBytes": quota_bytes(user), "vaults": vaults_of(user["id"]),
                "sessionId": user["session_id"]}

    @app.put("/v1/account/password")
    def change_password(body: PasswordChange, user=Depends(auth_or_recovery)):
        if user["scope"] == "full":
            cur = b64(body.currentAuthKey, 32, "currentAuthKey")
            if not security.equal(security.sha256(cur), user["auth_hash"]):
                raise ApiError(401, "bad_credentials")
        b64(body.kdf.salt, 16, "kdf.salt")
        new_hash = security.sha256(b64(body.authKey, 32, "authKey"))
        mine = {v["id"] for v in vaults_of(user["id"])}
        wraps = {w.vaultId: wrap_bytes(w.wrap, "wrap") for w in body.wraps}
        if set(wraps) != mine:
            raise ApiError(400, "bad_request", "chybí nebo přebývá obal klíče některého trezoru")
        c = con()
        with db.tx(c):
            c.execute("UPDATE users SET auth_hash = ?, kdf = ? WHERE id = ?",
                      (new_hash, body.kdf.model_dump_json(), user["id"]))
            for vid, w in wraps.items():
                c.execute("UPDATE members SET wrap_password = ? WHERE vault_id = ? AND user_id = ?", (w, vid, user["id"]))
            # ostatní relace (i ukradené) končí; aktuální zůstává
            c.execute("DELETE FROM sessions WHERE user_id = ? AND id != ?", (user["id"], user["session_id"]))
            if user["scope"] == "recovery":
                c.execute("DELETE FROM sessions WHERE id = ?", (user["session_id"],))
        return {"ok": True, "relogin": user["scope"] == "recovery"}

    @app.put("/v1/account/recovery")
    def change_recovery(body: RecoveryChange, user=Depends(auth)):
        mine = {v["id"] for v in vaults_of(user["id"])}
        wraps = {w.vaultId: wrap_bytes(w.wrap, "wrap") for w in body.wraps}
        if set(wraps) != mine:
            raise ApiError(400, "bad_request", "chybí nebo přebývá obal klíče některého trezoru")
        c = con()
        with db.tx(c):
            c.execute("UPDATE users SET recovery_hash = ? WHERE id = ?",
                      (security.sha256(b64(body.recoveryAuth, 32, "recoveryAuth")), user["id"]))
            for vid, w in wraps.items():
                c.execute("UPDATE members SET wrap_recovery = ? WHERE vault_id = ? AND user_id = ?", (w, vid, user["id"]))
        return {"ok": True}

    @app.get("/v1/account/sessions")
    def sessions(user=Depends(auth)):
        rows = con().execute("SELECT id, device, created, last_seen, ip, scope FROM sessions WHERE user_id = ? "
                             "AND refresh_exp > ? ORDER BY last_seen DESC", (user["id"], db.now())).fetchall()
        return {"sessions": [{**dict(r), "current": r["id"] == user["session_id"]} for r in rows]}

    @app.delete("/v1/account/sessions/{session_id}")
    def revoke(session_id: int, user=Depends(auth)):
        con().execute("DELETE FROM sessions WHERE id = ? AND user_id = ?", (session_id, user["id"]))
        return {"ok": True}

    @app.get("/v1/account/logins")
    def logins(user=Depends(auth)):
        rows = con().execute("SELECT ts, ip, ok, kind FROM login_log WHERE user_id = ? ORDER BY ts DESC LIMIT 50",
                             (user["id"],)).fetchall()
        return {"logins": [dict(r) for r in rows]}

    @app.post("/v1/account/totp/setup")
    def totp_setup(user=Depends(auth)):
        if user["totp_enabled"]:
            raise ApiError(409, "totp_enabled")
        s = security.totp_secret()
        con().execute("UPDATE users SET totp_secret = ? WHERE id = ?", (s, user["id"]))
        return {"secret": s, "uri": security.totp_uri(s, user["email"], cfg.name)}

    @app.post("/v1/account/totp/enable")
    def totp_enable(body: TotpCode, user=Depends(auth)):
        if not user["totp_secret"] or not security.totp_verify(user["totp_secret"], body.code):
            raise ApiError(400, "bad_totp")
        con().execute("UPDATE users SET totp_enabled = 1 WHERE id = ?", (user["id"],))
        return {"ok": True}

    @app.post("/v1/account/totp/disable")
    def totp_disable(body: TotpCode, user=Depends(auth)):
        if user["totp_enabled"] and not security.totp_verify(user["totp_secret"], body.code):
            raise ApiError(400, "bad_totp")
        con().execute("UPDATE users SET totp_enabled = 0, totp_secret = NULL WHERE id = ?", (user["id"],))
        return {"ok": True}

    @app.post("/v1/account/delete")
    def delete_account(body: DeleteAccount, user=Depends(auth)):
        if not security.equal(security.sha256(b64(body.authKey, 32, "authKey")), user["auth_hash"]):
            raise ApiError(401, "bad_credentials")
        delete_user(cfg, con(), user["id"])
        return {"ok": True}

    # ---------- synchronizace záznamů ----------

    @app.post("/v1/vaults/{vault_id}/push")
    def push(vault_id: str, body: Push, vault=Depends(member)):
        if len(body.records) > MAX_PUSH:
            raise ApiError(413, "too_many", f"nejvýš {MAX_PUSH} záznamů najednou")
        prepared = []
        for r in body.records:
            if not COLLECTION_RE.match(r.collection) or not UUID_RE.match(r.uid):
                raise ApiError(400, "bad_request", f"neplatná kolekce nebo uid: {r.collection}/{r.uid}")
            data = None
            if r.data is not None:
                data = b64(r.data, what="data")
                if len(data) > MAX_RECORD:
                    raise ApiError(413, "record_too_large")
                if not crypto.looks_encrypted(data, crypto.KIND_RECORD):
                    raise ApiError(400, "not_encrypted", f"{r.collection}/{r.uid} není šifrovaný záznam")
            elif not r.deleted:
                raise ApiError(400, "bad_request", "chybí data")
            prepared.append((r, data))
        c = con()
        accepted, conflicts = [], []
        with db.tx(c):
            v = c.execute("SELECT seq, used_bytes FROM vaults WHERE id = ?", (vault_id,)).fetchone()
            seq, used = v["seq"], v["used_bytes"]
            quota = vault_quota(vault_id)
            for r, data in prepared:
                cur = c.execute("SELECT seq, deleted, data FROM records WHERE vault_id = ? AND collection = ? AND uid = ?",
                                (vault_id, r.collection, r.uid)).fetchone()
                if (cur["seq"] if cur else 0) != r.baseSeq:
                    conflicts.append({"collection": r.collection, "uid": r.uid, "seq": cur["seq"] if cur else 0,
                                      "deleted": bool(cur["deleted"]) if cur else True,
                                      "data": crypto.b64e(cur["data"]) if cur and cur["data"] else None})
                    continue
                delta = len(data or b"") - len(cur["data"] or b"" if cur else b"")
                if quota and delta > 0 and used + delta > quota:
                    raise ApiError(413, "quota_exceeded")
                seq += 1
                used += delta
                c.execute("INSERT INTO records (vault_id, collection, uid, seq, deleted, data, updated) VALUES (?,?,?,?,?,?,?) "
                          "ON CONFLICT (vault_id, collection, uid) DO UPDATE SET seq = excluded.seq, "
                          "deleted = excluded.deleted, data = excluded.data, updated = excluded.updated",
                          (vault_id, r.collection, r.uid, seq, int(r.deleted), data, db.now()))
                accepted.append({"collection": r.collection, "uid": r.uid, "seq": seq})
            c.execute("UPDATE vaults SET seq = ?, used_bytes = ? WHERE id = ?", (seq, used, vault_id))
        return {"seq": seq, "accepted": accepted, "conflicts": conflicts}

    @app.get("/v1/vaults/{vault_id}/changes")
    def changes(vault_id: str, since: int = Query(0, ge=0), limit: int = Query(500, ge=1, le=MAX_PUSH),
                vault=Depends(member)):
        if since and since < vault["purged_seq"]:
            # klient byl offline déle, než se drží smazané záznamy → musí stáhnout vše a porovnat
            return {"reset": True, "seq": vault["seq"], "records": [], "hasMore": False}
        rows = con().execute("SELECT collection, uid, seq, deleted, data FROM records WHERE vault_id = ? AND seq > ? "
                             "ORDER BY seq LIMIT ?", (vault_id, since, limit + 1)).fetchall()
        more = len(rows) > limit
        rows = rows[:limit]
        return {"reset": False, "seq": vault["seq"], "hasMore": more,
                "records": [{"collection": r["collection"], "uid": r["uid"], "seq": r["seq"], "deleted": bool(r["deleted"]),
                             "data": crypto.b64e(r["data"]) if r["data"] else None} for r in rows]}

    # ---------- soubory ----------

    def blob_file(vault_id: str, fid: str):
        return cfg.blob_path / vault_id / fid[:2] / fid

    def check_fid(fid: str) -> None:
        if not FILE_ID_RE.match(fid):
            raise ApiError(400, "bad_request", "fileId = 64 hex znaků")

    @app.get("/v1/vaults/{vault_id}/blobs")
    def list_blobs(vault_id: str, vault=Depends(member)):
        rows = con().execute("SELECT id, size FROM blobs WHERE vault_id = ?", (vault_id,)).fetchall()
        return {"blobs": [dict(r) for r in rows]}

    @app.put("/v1/vaults/{vault_id}/blobs/{fid}")
    async def put_blob(vault_id: str, fid: str, req: Request, vault=Depends(member)):
        check_fid(fid)
        if not files_enabled():
            raise ApiError(403, "files_disabled", "server nepřijímá soubory, synchronizují se jen data")
        limit = cfg.max_upload_mb * 1024 * 1024
        if int(req.headers.get("content-length") or 0) > limit:
            raise ApiError(413, "too_large")
        data = bytearray()
        async for chunk in req.stream():
            data += chunk
            if len(data) > limit:
                raise ApiError(413, "too_large")
        if not crypto.looks_encrypted(bytes(data[:crypto.HEADER + crypto.SS_ABYTES]), crypto.KIND_FILE):
            raise ApiError(400, "not_encrypted", "soubor není šifrovaný")
        c = con()
        with db.tx(c):
            if c.execute("SELECT 1 FROM blobs WHERE vault_id = ? AND id = ?", (vault_id, fid)).fetchone():
                return {"ok": True, "existed": True}
            used = c.execute("SELECT used_bytes FROM vaults WHERE id = ?", (vault_id,)).fetchone()[0]
            quota = vault_quota(vault_id)
            if quota and used + len(data) > quota:
                raise ApiError(413, "quota_exceeded")
            path = blob_file(vault_id, fid)
            path.parent.mkdir(parents=True, exist_ok=True)
            tmp = path.with_suffix(".tmp")
            tmp.write_bytes(data)
            os.replace(tmp, path)
            c.execute("INSERT INTO blobs (vault_id, id, size, created) VALUES (?,?,?,?)", (vault_id, fid, len(data), db.now()))
            c.execute("UPDATE vaults SET used_bytes = used_bytes + ? WHERE id = ?", (len(data), vault_id))
        return {"ok": True, "existed": False}

    @app.get("/v1/vaults/{vault_id}/blobs/{fid}")
    def get_blob(vault_id: str, fid: str, vault=Depends(member)):
        check_fid(fid)
        path = blob_file(vault_id, fid)
        if not path.exists():
            raise ApiError(404, "not_found")
        return FileResponse(path, media_type="application/octet-stream")

    @app.head("/v1/vaults/{vault_id}/blobs/{fid}")
    def head_blob(vault_id: str, fid: str, vault=Depends(member)):
        check_fid(fid)
        row = con().execute("SELECT size FROM blobs WHERE vault_id = ? AND id = ?", (vault_id, fid)).fetchone()
        if row is None:
            return Response(status_code=404)
        return Response(headers={"content-length": str(row["size"])})

    @app.delete("/v1/vaults/{vault_id}/blobs/{fid}")
    def delete_blob(vault_id: str, fid: str, vault=Depends(member)):
        check_fid(fid)
        c = con()
        with db.tx(c):
            row = c.execute("SELECT size FROM blobs WHERE vault_id = ? AND id = ?", (vault_id, fid)).fetchone()
            if row:
                c.execute("DELETE FROM blobs WHERE vault_id = ? AND id = ?", (vault_id, fid))
                c.execute("UPDATE vaults SET used_bytes = MAX(0, used_bytes - ?) WHERE id = ?", (row["size"], vault_id))
        blob_file(vault_id, fid).unlink(missing_ok=True)
        return {"ok": True}

    # ---------- veřejné odkazy (faktury) ----------

    PUBLIC_ID = r"^[A-Za-z0-9_-]{16,64}$"
    MAX_PUBLIC_DOCS = 1000

    def check_public_id(pid: str) -> None:
        if not re.match(PUBLIC_ID, pid):
            raise ApiError(404, "not_found")

    @app.put("/v1/vaults/{vault_id}/public/{pid}")
    async def put_public(vault_id: str, pid: str, req: Request, expires: int | None = None, vault=Depends(member)):
        """Nahraje nebo přepíše šifrovaný dokument pro veřejný odkaz; expires = unixový čas konce platnosti."""
        check_public_id(pid)
        data = bytearray()
        async for chunk in req.stream():
            data += chunk
            if len(data) > MAX_RECORD:
                raise ApiError(413, "record_too_large")
        if not crypto.looks_encrypted(bytes(data), crypto.KIND_PUBLIC):
            raise ApiError(400, "not_encrypted", "dokument není šifrovaný")
        c = con()
        with db.tx(c):
            row = c.execute("SELECT vault_id FROM public_docs WHERE id = ?", (pid,)).fetchone()
            if row and row[0] != vault_id:
                raise ApiError(409, "conflict", "odkaz patří jinému trezoru")
            if row:
                c.execute("UPDATE public_docs SET data = ?, expires = ?, updated = ? WHERE id = ?", (bytes(data), expires, db.now(), pid))
            else:
                if c.execute("SELECT COUNT(*) FROM public_docs WHERE vault_id = ?", (vault_id,)).fetchone()[0] >= MAX_PUBLIC_DOCS:
                    raise ApiError(413, "too_many", "příliš mnoho veřejných odkazů")
                c.execute("INSERT INTO public_docs (id, vault_id, data, expires, updated) VALUES (?,?,?,?,?)",
                          (pid, vault_id, bytes(data), expires, db.now()))
        return {"ok": True}

    @app.delete("/v1/vaults/{vault_id}/public/{pid}")
    def delete_public(vault_id: str, pid: str, vault=Depends(member)):
        check_public_id(pid)
        c = con()
        with db.tx(c):
            c.execute("DELETE FROM public_docs WHERE id = ? AND vault_id = ?", (pid, vault_id))
        return {"ok": True}

    @app.get("/v1/public/{pid}")
    def get_public(pid: str):
        """Veřejné čtení bez přihlášení: jen šifrovaná data, klíč zná jen ten, kdo má odkaz."""
        check_public_id(pid)
        row = con().execute("SELECT data, expires, updated FROM public_docs WHERE id = ?", (pid,)).fetchone()
        if not row:
            raise ApiError(404, "not_found", "odkaz neexistuje nebo byl zrušen")
        if row["expires"] is not None and row["expires"] < db.now():
            raise ApiError(410, "expired", "platnost odkazu vypršela")
        return Response(bytes(row["data"]), media_type="application/octet-stream",
                        headers={"Cache-Control": "no-store", "X-Robots-Tag": "noindex", "X-Updated": str(row["updated"])})

    @app.exception_handler(HTTPException)
    async def http_error(_req: Request, exc: HTTPException):
        detail = exc.detail if isinstance(exc.detail, dict) else {"error": "error", "message": str(exc.detail)}
        return JSONResponse(detail, status_code=exc.status_code, headers=getattr(exc, "headers", None))

    # Web na stejné adrese jako API (bez CORS). Mount až po API, takže /v1 a /.well-known mají přednost.
    if cfg.web_dir:
        import mimetypes
        from fastapi.staticfiles import StaticFiles
        mimetypes.add_type("application/wasm", ".wasm")
        mimetypes.add_type("text/javascript", ".mjs")
        mimetypes.add_type("application/manifest+json", ".webmanifest")

        class WebFiles(StaticFiles):
            # index.html vždy ověřit (nová verze webu hned), soubory s hashem v názvu (assets/) cachovat natrvalo
            def file_response(self, full_path, *args, **kwargs):
                r = super().file_response(full_path, *args, **kwargs)
                name = str(full_path).replace("\\", "/")
                r.headers["Cache-Control"] = "public, max-age=31536000, immutable" if "/assets/" in name else "no-cache"
                return r

        @app.middleware("http")
        async def public_link_pages(request: Request, call_next):
            # veřejný odkaz na fakturu /f/<id>: stránka webu; relativní cesty (assets/) z ní míří pod /f/
            path = request.scope["path"]
            if re.match(r"^/f/[A-Za-z0-9_-]+/?$", path):
                request.scope["path"] = "/"
            elif path.startswith("/f/"):
                request.scope["path"] = path[2:]
            return await call_next(request)

        app.mount("/", WebFiles(directory=cfg.web_dir, html=True), name="web")

    return app


def delete_user(cfg: Config, c: sqlite3.Connection, user_id: int) -> None:
    """Smaže uživatele, jeho relace a trezory, jejichž je vlastníkem (včetně souborů)."""
    import shutil
    with db.tx(c):
        owned = [r[0] for r in c.execute("SELECT vault_id FROM members WHERE user_id = ? AND role = 'owner'", (user_id,))]
        for vid in owned:
            c.execute("DELETE FROM vaults WHERE id = ?", (vid,))
        c.execute("DELETE FROM users WHERE id = ?", (user_id,))
        c.execute("DELETE FROM login_log WHERE user_id = ?", (user_id,))
    for vid in owned:
        shutil.rmtree(cfg.blob_path / vid, ignore_errors=True)
