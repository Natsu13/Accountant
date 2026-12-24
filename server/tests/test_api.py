import os
import uuid

import pytest
from fastapi.testclient import TestClient

from accountant_server import cli, crypto, db, security
from accountant_server.app import create_app
from accountant_server.config import Config


def make(tmp_path, **kw) -> tuple[Config, TestClient]:
    cfg = Config(data_dir=str(tmp_path / "data"), **kw)
    return cfg, TestClient(create_app(cfg))


class Acct:
    """Klient tak, jak ho bude dělat aplikace: klíče vznikají u klienta, server dostane jen obaly a hashe."""

    def __init__(self, email):
        self.email = email
        self.salt = os.urandom(16)
        self.auth, self.kek = os.urandom(32), os.urandom(32)  # v testu místo Argon2 (server ho nepočítá)
        self.mk, self.rk = os.urandom(32), os.urandom(32)
        self.vault = str(uuid.uuid4())

    def register_body(self, invite=None):
        return {"email": self.email, "authKey": crypto.b64e(self.auth),
                "kdf": {"alg": "argon2id13", "ops": 3, "mem": 64 * 1024 * 1024, "salt": crypto.b64e(self.salt)},
                "vaultId": self.vault,
                "wrapPassword": crypto.b64e(crypto.wrap_key(self.kek, self.mk, "password", self.vault)),
                "wrapRecovery": crypto.b64e(crypto.wrap_key(self.rk, self.mk, "recovery", self.vault)),
                "recoveryAuth": crypto.b64e(crypto.recovery_auth(self.rk)), "invite": invite, "device": "test"}

    def rec(self, uid, obj, base=0, collection="transactions"):
        env = crypto.seal_record(self.mk, self.vault, collection, uid, obj.encode())
        return {"collection": collection, "uid": uid, "baseSeq": base, "data": crypto.b64e(env)}


def h(tok):
    return {"Authorization": f"Bearer {tok}"}


def register(c, a, invite=None):
    r = c.post("/v1/auth/register", json=a.register_body(invite))
    assert r.status_code == 200, r.text
    return r.json()


def test_single_mode_and_login(tmp_path):
    _, c = make(tmp_path)
    assert c.get("/.well-known/accountant").json()["registration"] == "open"
    a = Acct("ja@example.cz")
    t = register(c, a)
    assert t["vaults"][0]["id"] == a.vault
    wk = c.get("/.well-known/accountant").json()
    assert wk["registration"] == "closed" and wk["mode"] == "single" and wk["tls"] is False
    assert c.post("/v1/auth/register", json=Acct("cizi@example.cz").register_body()).status_code == 403

    # prelogin: skutečná sůl vs. stálá falešná
    assert c.post("/v1/auth/prelogin", json={"email": "JA@example.cz"}).json()["kdf"]["salt"] == crypto.b64e(a.salt)
    f1 = c.post("/v1/auth/prelogin", json={"email": "nikdo@x.cz"}).json()["kdf"]["salt"]
    assert f1 == c.post("/v1/auth/prelogin", json={"email": "nikdo@x.cz"}).json()["kdf"]["salt"]

    bad = c.post("/v1/auth/login", json={"email": a.email, "authKey": crypto.b64e(os.urandom(32))})
    assert bad.status_code == 401 and bad.json()["error"] == "bad_credentials"
    ok = c.post("/v1/auth/login", json={"email": a.email, "authKey": crypto.b64e(a.auth), "device": "pc"}).json()
    unwrapped = crypto.unwrap_key(a.kek, crypto.b64d(ok["vaults"][0]["wrapPassword"]), "password", a.vault)
    assert unwrapped == a.mk

    # refresh rotuje: starý refresh token už neplatí
    new = c.post("/v1/auth/refresh", json={"refreshToken": ok["refreshToken"]}).json()
    assert c.post("/v1/auth/refresh", json={"refreshToken": ok["refreshToken"]}).status_code == 401
    assert c.get("/v1/account", headers=h(new["accessToken"])).json()["email"] == a.email
    assert c.get("/v1/account", headers=h(ok["accessToken"])).status_code == 401

    sessions = c.get("/v1/account/sessions", headers=h(new["accessToken"])).json()["sessions"]
    assert len(sessions) == 2
    other = next(s for s in sessions if not s["current"])
    c.delete(f"/v1/account/sessions/{other['id']}", headers=h(new["accessToken"]))
    assert c.get("/v1/account", headers=h(t["accessToken"])).status_code == 401


def test_sync_records_and_conflicts(tmp_path):
    cfg, c = make(tmp_path)
    a = Acct("ja@example.cz")
    tok = h(register(c, a)["accessToken"])
    base = f"/v1/vaults/{a.vault}"
    u1, u2 = str(uuid.uuid4()), str(uuid.uuid4())
    r = c.post(f"{base}/push", json={"records": [a.rec(u1, '{"a":1}'), a.rec(u2, '{"b":2}')]}, headers=tok).json()
    assert r["seq"] == 2 and not r["conflicts"]

    # druhé zařízení upraví u1 se správným baseSeq, první se zastaralým → konflikt s aktuální verzí
    assert c.post(f"{base}/push", json={"records": [a.rec(u1, '{"a":2}', base=1)]}, headers=tok).json()["seq"] == 3
    r = c.post(f"{base}/push", json={"records": [a.rec(u1, '{"a":3}', base=1)]}, headers=tok).json()
    assert r["accepted"] == [] and r["conflicts"][0]["seq"] == 3
    cur = crypto.open_record(a.mk, a.vault, "transactions", u1, crypto.b64d(r["conflicts"][0]["data"]))
    assert cur == b'{"a":2}'

    # smazání
    r = c.post(f"{base}/push", json={"records": [{"collection": "transactions", "uid": u2, "baseSeq": 2,
                                                   "deleted": True}]}, headers=tok).json()
    assert r["seq"] == 4

    ch = c.get(f"{base}/changes", params={"since": 0, "limit": 1}, headers=tok).json()
    assert ch["hasMore"] and len(ch["records"]) == 1
    ch = c.get(f"{base}/changes", params={"since": 2}, headers=tok).json()
    assert [(x["uid"], x["seq"], x["deleted"]) for x in ch["records"]] == [(u1, 3, False), (u2, 4, True)]

    # nešifrovaná data server odmítne
    plain = {"collection": "transactions", "uid": str(uuid.uuid4()), "data": crypto.b64e(b'{"amount": 100}' * 10)}
    assert c.post(f"{base}/push", json={"records": [plain]}, headers=tok).json()["error"] == "not_encrypted"
    # záznam svázaný s jiným uid nejde přečíst (server ho nemůže prohodit)
    with pytest.raises(crypto.CryptoError):
        crypto.open_record(a.mk, a.vault, "transactions", u2, crypto.b64d(c.get(f"{base}/changes", headers=tok)
                                                                         .json()["records"][0]["data"]))
    assert cli.verify(cfg) == 0

    # úklid tombstonů → klient s příliš starým `since` dostane reset
    con = db.connect(cfg)
    con.execute("UPDATE records SET updated = 0 WHERE deleted = 1")
    assert cli.purge(cfg) == 1
    assert c.get(f"{base}/changes", params={"since": 1}, headers=tok).json()["reset"] is True
    assert c.get(f"{base}/changes", params={"since": 4}, headers=tok).json()["reset"] is False

    # verify najde nešifrovaný obsah
    con.execute("UPDATE records SET data = ? WHERE uid = ?", (b'{"amount": 1}' + bytes(100), u1))
    assert cli.verify(cfg) == 1


def test_blobs_and_quota(tmp_path):
    cfg, c = make(tmp_path, default_quota_mb=1)
    a = Acct("ja@example.cz")
    tok = h(register(c, a)["accessToken"])
    base = f"/v1/vaults/{a.vault}/blobs"
    data = os.urandom(300_000)
    fid, blob = crypto.seal_file(a.mk, data)
    assert c.put(f"{base}/{fid}", content=blob, headers=tok).json() == {"ok": True, "existed": False}
    assert c.put(f"{base}/{fid}", content=blob, headers=tok).json()["existed"] is True
    assert c.head(f"{base}/{fid}", headers=tok).status_code == 200
    assert crypto.open_file(a.mk, fid, c.get(f"{base}/{fid}", headers=tok).content) == data
    assert c.put(f"{base}/{'0' * 64}", content=b"\xff\xd8\xff" + os.urandom(100), headers=tok).json()["error"] == "not_encrypted"
    assert c.get("/v1/account", headers=tok).json()["vaults"][0]["usedBytes"] == len(blob)
    big = crypto.seal_file(a.mk, os.urandom(900_000))
    assert c.put(f"{base}/{big[0]}", content=big[1], headers=tok).json()["error"] == "quota_exceeded"
    assert c.delete(f"{base}/{fid}", headers=tok).status_code == 200
    assert c.get(f"{base}/{fid}", headers=tok).status_code == 404
    assert c.get("/v1/account", headers=tok).json()["vaults"][0]["usedBytes"] == 0
    assert cli.verify(cfg) == 0


def test_public_docs(tmp_path):
    web = tmp_path / "web"
    (web / "assets").mkdir(parents=True)
    (web / "index.html").write_text("<html>web</html>")
    (web / "assets" / "app.js").write_text("console.log(1)")
    _, c = make(tmp_path, web_dir=str(web))
    a = Acct("ja@example.cz")
    tok = h(register(c, a)["accessToken"])
    pid, key = "AbCdEfGhIjKlMnOpQrStUv", os.urandom(32)
    doc = crypto.seal_public(key, pid, b'{"html":"<p>faktura</p>"}')
    url = f"/v1/vaults/{a.vault}/public/{pid}"
    assert c.get(f"/v1/public/{pid}").status_code == 404
    assert c.put(url, content=doc).status_code == 401
    assert c.put(url, content=b"plain" * 40, headers=tok).json()["error"] == "not_encrypted"
    assert c.put(url, content=doc, headers=tok).json() == {"ok": True}
    r = c.get(f"/v1/public/{pid}")
    assert r.status_code == 200 and r.headers["cache-control"] == "no-store"
    assert crypto.open_public(key, pid, r.content) == b'{"html":"<p>faktura</p>"}'
    # přepsání a platnost
    doc2 = crypto.seal_public(key, pid, b'{"html":"<p>uhrazeno</p>"}')
    assert c.put(url + "?expires=1", content=doc2, headers=tok).json() == {"ok": True}
    assert c.get(f"/v1/public/{pid}").json()["error"] == "expired"
    assert c.put(url, content=doc2, headers=tok).json() == {"ok": True}
    assert crypto.open_public(key, pid, c.get(f"/v1/public/{pid}").content) == b'{"html":"<p>uhrazeno</p>"}'
    # stránka webu na /f/<id>, assets relativně pod /f/
    assert c.get(f"/f/{pid}").text == "<html>web</html>"
    assert c.get("/f/assets/app.js").text == "console.log(1)"
    assert c.delete(url, headers=tok).json() == {"ok": True}
    assert c.get(f"/v1/public/{pid}").status_code == 404


def test_totp(tmp_path):
    _, c = make(tmp_path)
    a = Acct("ja@example.cz")
    tok = h(register(c, a)["accessToken"])
    secret = c.post("/v1/account/totp/setup", headers=tok).json()["secret"]
    assert c.post("/v1/account/totp/enable", json={"code": "000000"}, headers=tok).status_code in (400, 200)
    c.post("/v1/account/totp/enable", json={"code": security.totp_code(secret)}, headers=tok)
    body = {"email": a.email, "authKey": crypto.b64e(a.auth)}
    assert c.post("/v1/auth/login", json=body).json()["error"] == "totp_required"
    assert c.post("/v1/auth/login", json={**body, "totp": "123456" if security.totp_code(secret) != "123456" else "654321"}).status_code == 401
    assert c.post("/v1/auth/login", json={**body, "totp": security.totp_code(secret)}).status_code == 200


def test_recovery_and_password_change(tmp_path):
    _, c = make(tmp_path)
    a = Acct("ja@example.cz")
    first = register(c, a)
    bad = c.post("/v1/auth/recover", json={"email": a.email, "recoveryAuth": crypto.b64e(os.urandom(32))})
    assert bad.status_code == 401
    r = c.post("/v1/auth/recover", json={"email": a.email, "recoveryAuth": crypto.b64e(crypto.recovery_auth(a.rk))}).json()
    assert r["scope"] == "recovery" and "refreshToken" not in r
    mk = crypto.unwrap_key(a.rk, crypto.b64d(r["vaults"][0]["wrapRecovery"]), "recovery", a.vault)
    assert mk == a.mk
    rt = h(r["accessToken"])
    assert c.get("/v1/account", headers=rt).status_code == 403  # obnovovací relace nesmí nic jiného
    new_auth, new_kek = os.urandom(32), os.urandom(32)
    body = {"authKey": crypto.b64e(new_auth),
            "kdf": {"alg": "argon2id13", "ops": 3, "mem": 64 * 1024 * 1024, "salt": crypto.b64e(os.urandom(16))},
            "wraps": [{"vaultId": a.vault, "wrap": crypto.b64e(crypto.wrap_key(new_kek, mk, "password", a.vault))}]}
    assert c.put("/v1/account/password", json=body, headers=rt).json()["relogin"] is True
    assert c.get("/v1/account", headers=h(first["accessToken"])).status_code == 401  # staré relace končí
    assert c.post("/v1/auth/login", json={"email": a.email, "authKey": crypto.b64e(a.auth)}).status_code == 401
    ok = c.post("/v1/auth/login", json={"email": a.email, "authKey": crypto.b64e(new_auth)}).json()
    assert crypto.unwrap_key(new_kek, crypto.b64d(ok["vaults"][0]["wrapPassword"]), "password", a.vault) == a.mk

    # běžná změna hesla vyžaduje současné heslo
    body["currentAuthKey"] = crypto.b64e(os.urandom(32))
    assert c.put("/v1/account/password", json=body, headers=h(ok["accessToken"])).status_code == 401


def test_multi_invite_and_isolation(tmp_path):
    cfg, c = make(tmp_path, mode="multi", registration="invite")
    a, b = Acct("a@example.cz"), Acct("b@example.cz")
    assert c.post("/v1/auth/register", json=a.register_body()).json()["error"] == "invite_required"
    codes = []
    for _ in range(2):
        code = security.new_token()[:16]
        db.connect(cfg).execute("INSERT INTO invites (code_hash, note, created, expires) VALUES (?,?,?,?)",
                                (security.token_hash(code), "", db.now(), db.now() + 3600))
        codes.append(code)
    ta = h(register(c, a, codes[0])["accessToken"])
    assert c.post("/v1/auth/register", json=b.register_body(codes[0])).json()["error"] == "invite_required"  # použitá
    tb = h(register(c, b, codes[1])["accessToken"])
    assert c.get("/v1/account", headers=ta).json()["isAdmin"] is True
    assert c.get("/v1/account", headers=tb).json()["isAdmin"] is False
    # B nevidí trezor A
    assert c.get(f"/v1/vaults/{a.vault}/changes", headers=tb).status_code == 404
    assert c.post(f"/v1/vaults/{a.vault}/push", json={"records": []}, headers=tb).status_code == 404

    # smazání účtu smaže i data
    assert c.post("/v1/account/delete", json={"authKey": crypto.b64e(b.auth)}, headers=tb).json()["ok"]
    assert c.post("/v1/auth/login", json={"email": b.email, "authKey": crypto.b64e(b.auth)}).status_code == 401
    assert db.connect(cfg).execute("SELECT COUNT(*) FROM vaults").fetchone()[0] == 1


def test_rate_limit(tmp_path):
    _, c = make(tmp_path)
    a = Acct("ja@example.cz")
    register(c, a)
    codes = [c.post("/v1/auth/login", json={"email": a.email, "authKey": crypto.b64e(os.urandom(32))}).status_code
             for _ in range(12)]
    assert codes[:10] == [401] * 10 and 429 in codes[10:]


def test_rates_year_validation(tmp_path):
    _, c = make(tmp_path)
    assert c.get("/v1/rates/cnb/2025").status_code == 401
    tok = register(c, Acct("rates@test.cz"))["accessToken"]
    assert c.get("/v1/rates/cnb/1980", headers=h(tok)).status_code == 400
    assert c.get("/v1/rates/cnb/2999", headers=h(tok)).status_code == 400


def test_vies_validation(tmp_path):
    _, c = make(tmp_path)
    assert c.get("/v1/vies/CZ/27082440").status_code == 401
    tok = register(c, Acct("vies@test.cz"))["accessToken"]
    assert c.get("/v1/vies/cz/27082440", headers=h(tok)).status_code == 400
    assert c.get("/v1/vies/CZ/27-082", headers=h(tok)).status_code == 400


def test_admin(tmp_path):
    cfg, c = make(tmp_path, mode="multi", registration="open", default_quota_mb=10)
    a, b = Acct("admin@example.cz"), Acct("user@example.cz")
    ta, tb = register(c, a)["accessToken"], register(c, b)["accessToken"]
    assert c.get("/v1/account", headers=h(ta)).json()["isAdmin"] is True   # první uživatel
    assert c.get("/v1/account", headers=h(tb)).json()["isAdmin"] is False
    assert c.get("/v1/admin/overview", headers=h(tb)).status_code == 403
    assert c.post(f"/v1/vaults/{b.vault}/push", headers=h(tb), json={"records": [b.rec(str(uuid.uuid4()), "x" * 100)]}).status_code == 200

    o = c.get("/v1/admin/overview", headers=h(ta)).json()
    assert o["users"] == 2 and o["records"] == 1 and o["usedBytes"] > 100 and o["registration"] == "open"
    users = {u["email"]: u for u in c.get("/v1/admin/users", headers=h(ta)).json()["users"]}
    ub = users["user@example.cz"]
    assert ub["records"] == 1 and ub["usedBytes"] > 100 and ub["quotaBytes"] == 10 * 1048576 and users["admin@example.cz"]["me"]

    # kvóta, blokace, vlastní účet chráněn
    assert c.put(f"/v1/admin/users/{ub['id']}", headers=h(ta), json={"setQuota": True, "quotaMb": 0}).status_code == 200
    assert c.put(f"/v1/admin/users/{ub['id']}", headers=h(ta), json={"blocked": True}).status_code == 200
    assert c.get("/v1/account", headers=h(tb)).status_code == 401  # relace zrušené
    me = users["admin@example.cz"]["id"]
    assert c.put(f"/v1/admin/users/{me}", headers=h(ta), json={"admin": False}).status_code == 400
    assert c.delete(f"/v1/admin/users/{me}", headers=h(ta)).status_code == 400
    ub2 = next(u for u in c.get("/v1/admin/users", headers=h(ta)).json()["users"] if u["id"] == ub["id"])
    assert ub2["blocked"] and ub2["quotaMb"] == 0 and ub2["quotaBytes"] == 0

    # oznámení a registrace
    assert c.put("/v1/admin/settings", headers=h(ta), json={"message": "Údržba v sobotu", "messageLevel": "warn",
                                                            "registration": "invite"}).status_code == 200
    wk = c.get("/.well-known/accountant").json()
    assert wk["message"] == "Údržba v sobotu" and wk["messageLevel"] == "warn" and wk["registration"] == "invite"
    assert c.post("/v1/auth/register", json=Acct("x@example.cz").register_body()).status_code == 403
    code = c.post("/v1/admin/invites", headers=h(ta), json={"note": "pro X", "days": 7}).json()["code"]
    register(c, Acct("x@example.cz"), invite=code)
    inv = c.get("/v1/admin/invites", headers=h(ta)).json()["invites"]
    assert inv[0]["usedBy"] == "x@example.cz"

    assert c.delete(f"/v1/admin/users/{ub['id']}", headers=h(ta)).status_code == 200
    assert len(c.get("/v1/admin/users", headers=h(ta)).json()["users"]) == 2
    assert any(l["kind"] == "register" for l in c.get("/v1/admin/logins", headers=h(ta)).json()["logins"])


def test_tax_years(tmp_path):
    cfg, c = make(tmp_path, mode="multi", registration="open")
    ta, tb = (register(c, Acct(e))["accessToken"] for e in ("admin@example.cz", "user@example.cz"))
    url, data = "/v1/admin/tax-years", {"formulas": {"mzda": "51663"}, "templates": {}, "extras": []}
    assert c.get("/v1/tax-years").status_code == 401
    assert c.put(f"{url}/2027", headers=h(tb), json={"data": data}).status_code == 403
    assert c.get(url, headers=h(tb)).status_code == 403
    assert c.put(f"{url}/2025", headers=h(ta), json={"data": data}).status_code == 400
    assert c.put(f"{url}/2027", headers=h(ta), json={"data": "x"}).status_code == 422
    # rozepsané vidí jen správce
    assert c.put(f"{url}/2027", headers=h(ta), json={"data": data}).status_code == 200
    assert c.get("/v1/tax-years", headers=h(tb)).json() == {"years": []}
    y = c.get(url, headers=h(ta)).json()["years"][0]
    assert y["year"] == 2027 and y["data"] is None and y["draft"] == data
    # zveřejněné všichni, prázdné objekty zůstanou objekty; další rozepsaná změna zveřejněné nemění
    assert c.put(f"{url}/2027", headers=h(ta), json={"data": data, "publish": True}).status_code == 200
    assert c.get("/v1/tax-years", headers=h(tb)).json() == {"years": [{"year": 2027, "data": data}]}
    assert c.put(f"{url}/2027", headers=h(ta), json={"data": {"note": "ž"}}).status_code == 200
    assert c.get("/v1/tax-years", headers=h(tb)).json()["years"][0]["data"] == data
    assert c.get(url, headers=h(ta)).json()["years"][0]["draft"] == {"note": "ž"}
    assert c.delete(f"{url}/2027", headers=h(ta)).status_code == 200
    assert c.get("/v1/tax-years", headers=h(tb)).json() == {"years": []}


def test_first_user_becomes_admin_on_old_db(tmp_path):
    cfg, c = make(tmp_path, mode="multi", registration="open")
    register(c, Acct("a@example.cz"))
    con = db.connect(cfg)
    con.execute("UPDATE users SET is_admin = 0")
    con.close()
    db.init(cfg)
    con = db.connect(cfg)
    assert con.execute("SELECT is_admin FROM users WHERE email = 'a@example.cz'").fetchone()[0] == 1


def test_files_disabled(tmp_path):
    cfg, c = make(tmp_path, files_enabled=False)
    a = Acct("ja@example.cz")
    t = register(c, a)["accessToken"]
    assert c.get("/.well-known/accountant").json()["files"] is False
    fid, blob = crypto.seal_file(a.mk, os.urandom(1000))
    r = c.put(f"/v1/vaults/{a.vault}/blobs/{fid}", content=blob, headers=h(t))
    assert r.status_code == 403 and r.json()["error"] == "files_disabled"
    # data se synchronizují dál
    assert c.post(f"/v1/vaults/{a.vault}/push", json={"records": [a.rec(str(uuid.uuid4()), "{}")]}, headers=h(t)).json()["seq"] == 1
    # správce může soubory zapnout
    assert c.put("/v1/admin/settings", json={"files": True}, headers=h(t)).status_code == 200
    assert c.get("/.well-known/accountant").json()["files"] is True
    assert c.put(f"/v1/vaults/{a.vault}/blobs/{fid}", content=blob, headers=h(t)).json()["ok"] is True
