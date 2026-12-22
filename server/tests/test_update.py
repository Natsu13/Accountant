"""Aktualizace serveru podepsaným zipem: kontrola balíku, instalace, návrat a dohled (skutečný proces)."""
import hashlib
import json
import os
import socket
import subprocess
import sys
import time
import zipfile
from io import BytesIO
from pathlib import Path

import httpx
import pytest
from fastapi.testclient import TestClient

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts"))
import pack_server  # noqa: E402
from accountant_server import crypto, updater  # noqa: E402
from accountant_server.app import create_app  # noqa: E402
from accountant_server.config import Config  # noqa: E402
from test_api import Acct, h, register  # noqa: E402

PKG = Path(updater.__file__).parent


@pytest.fixture(scope="session")
def keys(tmp_path_factory):
    d = tmp_path_factory.mktemp("keys") / "k"
    pem, ed = pack_server.keygen(d)
    return d, pem, ed


def files(version="99.0", **extra) -> dict[str, bytes]:
    f = {f"accountant_server/{p.name}": p.read_bytes() for p in PKG.glob("*.py")}
    f["accountant_server/__init__.py"] = f'__version__ = "{version}"\n'.encode()
    f["web/index.html"] = f"web {version}".encode()
    return {**f, **{k.replace("__", "/"): v for k, v in extra.items()}}


def pack(keys, version="99.0", f=None, **info) -> bytes:
    return pack_server.package("python", version, f if f is not None else files(version), keys[0], **info)


def edit(data: bytes, change) -> bytes:
    with zipfile.ZipFile(BytesIO(data)) as z:
        c = {n: z.read(n) for n in z.namelist()}
    change(c)
    out = BytesIO()
    with zipfile.ZipFile(out, "w") as z:
        for n, b in c.items():
            z.writestr(n, b)
    return out.getvalue()


@pytest.fixture
def srv(tmp_path, keys):
    restarts = []
    cfg = Config(data_dir=str(tmp_path / "data"), mode="multi", registration="open", update_key=keys[2])
    c = TestClient(create_app(cfg, lambda: restarts.append(1)))
    a = Acct("admin@example.cz")
    t = h(register(c, a)["accessToken"])
    return cfg, c, a, t, restarts


def check(c, t, data):
    return c.post("/v1/admin/update/check", content=data, headers=t)


def test_only_admin(srv, keys):
    _, c, _, t, _ = srv
    other = h(register(c, Acct("jiny@example.cz"))["accessToken"])
    assert c.get("/v1/admin/update").status_code == 401
    assert c.get("/v1/admin/update", headers=other).status_code == 403
    assert check(c, other, pack(keys)).status_code == 403
    assert c.post("/v1/admin/update/install", json={"id": "x", "authKey": "x"}, headers=other).status_code == 403
    assert c.post("/v1/admin/update/rollback", json={"authKey": "x"}, headers=other).status_code == 403
    assert c.get("/v1/admin/update", headers=t).json()["problems"] == []


def test_rejects_bad_packages(srv, keys, tmp_path):
    cfg, c, _, t, _ = srv
    good = pack(keys)
    foreign = tmp_path / "foreign"
    pack_server.keygen(foreign)

    def swap(name, data):
        return lambda z: z.__setitem__(name, data)

    def rebadge(z):
        m = json.loads(z["update.json"])
        z["web/index.html"] = b"zlo"
        m["files"]["web/index.html"] = hashlib.sha256(b"zlo").hexdigest()
        z["update.json"] = json.dumps(m).encode()

    cases = {
        "bad_signature": [pack_server.package("python", "99.0", files(), foreign), edit(good, rebadge), edit(good, swap("update.sig", b"AAAA"))],
        "wrong_target": [pack_server.package("php", "99.0", {"src/App.php": b""}, keys[0])],
        "older_version": [pack(keys, "0.1")],
        "bad_package": [b"", b"neni zip", edit(good, swap("web/x.js", b"navic")), edit(good, swap("web/index.html", b"zlo")),
                        edit(good, lambda z: z.pop("web/index.html")), edit(good, lambda z: z.pop("update.sig")),
                        pack(keys, f=files(**{"web__..__..__x": b"x"})), pack(keys, f=files(evil=b"x")),
                        pack(keys, f=files(accountant_server__bad=b"") | {"accountant_server/bad.py": b"def ("}),
                        pack(keys, dependencies=["neexistujici-knihovna>=1"]), pack(keys, dependencies=["fastapi>=999"]),
                        pack(keys, python="9.9")],
    }
    for code, datas in cases.items():
        for i, d in enumerate(datas):
            r = check(c, t, d)
            assert (r.status_code, r.json()["error"]) == (400, code), (code, i, r.text)
    assert not (cfg.data_path / "update/upload.zip").exists()
    assert check(c, t, pack(keys, dependencies=["fastapi>=0.1", "pynacl"])).status_code == 200


def test_install_needs_password_and_checked_zip(srv, keys):
    cfg, c, a, t, restarts = srv
    r = check(c, t, pack(keys)).json()
    assert r["version"] == "99.0" and r["current"] == updater.__version__
    auth = crypto.b64e(a.auth)
    bad = c.post("/v1/admin/update/install", json={"id": r["id"], "authKey": crypto.b64e(b"x" * 32)}, headers=t)
    assert (bad.status_code, bad.json()["error"]) == (403, "bad_password")
    bad = c.post("/v1/admin/update/install", json={"id": "0" * 64, "authKey": auth}, headers=t)
    assert (bad.status_code, bad.json()["error"]) == (409, "not_staged")
    assert c.post("/v1/admin/update/rollback", json={"authKey": auth}, headers=t).json()["error"] == "no_previous"
    assert not restarts
    assert c.post("/v1/admin/update/install", json={"id": r["id"], "authKey": auth}, headers=t).json() == {"ok": True, "version": "99.0"}
    assert c.post("/v1/admin/update/install", json={"id": r["id"], "authKey": auth}, headers=t).json()["error"] == "update_running"
    time.sleep(1)
    assert restarts == [1]
    slot = updater.Store(cfg).state()["current"]
    assert (cfg.data_path / "update" / slot / "web/index.html").read_text() == "web 99.0"
    kinds = [(x["kind"], x["ok"]) for x in c.get("/v1/admin/logins", headers=t).json()["logins"]]
    assert ("update", 0) in kinds and ("update", 1) in kinds


def test_disabled_and_unsupervised(tmp_path, keys):
    for i, (key, restart) in enumerate((("", lambda: None), (keys[2], None))):
        c = TestClient(create_app(Config(data_dir=str(tmp_path / str(i)), update_key=key), restart))
        t = h(register(c, Acct("a@example.cz"))["accessToken"])
        assert len(c.get("/v1/admin/update", headers=t).json()["problems"]) == 1
        assert check(c, t, pack(keys)).json()["error"] == "update_unsupported"


def test_versions():
    v = updater.vtuple
    assert v("1.9") < v("1.10") < v("1.17") == v("1.17.0") < v("1.17.1") < v("2.0")


# ---------- dohled: skutečný server ----------

class Live:
    def __init__(self, tmp_path, key):
        with socket.socket() as s:
            s.bind(("127.0.0.1", 0))
            port = s.getsockname()[1]
        self.web = tmp_path / "web"
        self.web.mkdir()
        (self.web / "index.html").write_text("web puvodni")
        self.data = tmp_path / "data"
        env = {**os.environ, "ACCOUNTANT_DATA_DIR": str(self.data), "ACCOUNTANT_PORT": str(port), "ACCOUNTANT_WEB_DIR": str(self.web),
               "ACCOUNTANT_UPDATE_KEY": key}
        self.log = open(tmp_path / "log.txt", "wb")
        self.p = subprocess.Popen([sys.executable, "-m", "accountant_server", "serve"], env=env, cwd=PKG.parent,
                                  stdout=self.log, stderr=self.log)
        self.c = httpx.Client(base_url=f"http://127.0.0.1:{port}", timeout=10)

    def wait(self, version, timeout=40):
        end = time.monotonic() + timeout
        got = None
        while time.monotonic() < end:
            try:
                got = self.c.get("/.well-known/accountant").json()["version"]
                if got == version:
                    return
            except httpx.TransportError:
                pass
            time.sleep(0.2)
        raise AssertionError(f"čekám {version}, běží {got}")

    def install(self, a, t, data):
        r = check(self.c, t, data)
        assert r.status_code == 200, r.text
        r = self.c.post("/v1/admin/update/install", json={"id": r.json()["id"], "authKey": crypto.b64e(a.auth)}, headers=t)
        assert r.status_code == 200, r.text
        time.sleep(1)


@pytest.fixture
def live(tmp_path, keys):
    s = Live(tmp_path, keys[2])
    yield s
    s.c.close()
    s.p.kill()
    s.p.wait()
    s.log.close()


def test_live_update_fallback_and_rollback(live, keys):
    base = updater.__version__
    live.wait(base)
    a = Acct("a@example.cz")
    t = h(register(live.c, a)["accessToken"])
    assert live.c.get("/").text == "web puvodni"

    live.install(a, t, pack(keys, "99.0"))
    live.wait("99.0")
    assert live.c.get("/").text == "web 99.0"
    assert live.c.get("/v1/account", headers=t).json()["email"] == a.email  # relace i data zůstaly
    assert live.c.get("/v1/admin/update", headers=t).json()["previous"]["version"] == base

    # verze, která spadne při startu: dohled vrátí 99.0
    broken = files("99.1") | {"accountant_server/app.py": b"raise RuntimeError('rozbite')\n"}
    live.install(a, t, pack(keys, "99.1", broken))
    live.wait("99.0")
    st = live.c.get("/v1/admin/update", headers=t).json()
    assert st["failed"]["version"] == "99.1" and st["problems"] == []

    live.install(a, t, pack(keys, "99.2"))
    live.wait("99.2")
    assert live.c.post("/v1/admin/update/rollback", json={"authKey": crypto.b64e(a.auth)}, headers=t).json()["version"] == "99.0"
    live.wait("99.0")
    assert live.c.get("/").text == "web 99.0"


def test_live_child_ends_with_supervisor(live):
    live.wait(updater.__version__)
    live.p.kill()
    live.p.wait()
    end = time.monotonic() + 20
    while time.monotonic() < end:
        try:
            live.c.get("/v1/health")
        except httpx.TransportError:
            return
        time.sleep(0.2)
    raise AssertionError("server běží dál i bez dohledu")


# ---------- token pro nasazení ----------

def deploy_checks(c, a, t, good, bad):
    """Společné pro oba servery: vytvoření, meze a zrušení tokenu. Vrátí platný token."""
    auth = {"authKey": crypto.b64e(a.auth)}
    assert c.get("/v1/admin/update", headers=t).json()["deploy"] is None
    assert c.get("/v1/deploy").status_code == 401 and c.get("/v1/deploy", headers={"Authorization": "Bearer"}).status_code == 401
    assert c.get("/v1/deploy", headers=t).status_code == 401  # relace správce není token
    assert c.post("/v1/admin/deploy-token", json={"authKey": crypto.b64e(b"x" * 32)}, headers=t).json()["error"] == "bad_password"
    other = Acct("jiny@example.cz")
    o = h(register(c, other)["accessToken"])
    assert c.post("/v1/admin/deploy-token", json={"authKey": crypto.b64e(other.auth)}, headers=o).status_code == 403
    assert c.request("DELETE", "/v1/admin/deploy-token", headers=o).status_code == 403

    old = c.post("/v1/admin/deploy-token", json=auth, headers=t).json()["token"]
    tok = c.post("/v1/admin/deploy-token", json=auth, headers=t).json()["token"]
    assert c.get("/v1/deploy", headers=h(old)).status_code == 401  # nový nahradil starý
    st = c.get("/v1/deploy", headers=h(tok)).json()
    assert set(st) == {"target", "version", "problems", "failed"} and st["problems"] == []
    # nikam jinam token nepustí
    for m, p in (("GET", "/v1/account"), ("GET", "/v1/admin/users"), ("GET", "/v1/admin/update"), ("PUT", "/v1/admin/settings"),
                 ("POST", "/v1/admin/update/rollback"), ("POST", "/v1/admin/deploy-token")):
        assert c.request(m, p, headers=h(tok), json=auth if m != "GET" else None).status_code == 401, p
    assert c.post("/v1/deploy", content=bad, headers=h(tok)).json()["error"] == "bad_signature"
    assert c.post("/v1/deploy", content=good, headers=h(old)).status_code == 401

    c.request("DELETE", "/v1/admin/deploy-token", headers=t)
    assert c.get("/v1/deploy", headers=h(tok)).status_code == 401
    return c.post("/v1/admin/deploy-token", json=auth, headers=t).json()["token"]


def test_deploy_token(srv, keys, tmp_path):
    cfg, c, a, t, restarts = srv
    pack_server.keygen(tmp_path / "foreign")
    tok = deploy_checks(c, a, t, pack(keys), pack_server.package("python", "99.0", files(), tmp_path / "foreign"))
    assert tok not in (cfg.data_path / "accountant.db").read_bytes().decode("latin1")
    # autor přestal být správcem → token neplatí
    from accountant_server import db
    con = db.connect(cfg)
    for col, off, on in (("is_admin", 0, 1), ("blocked", 1, 0)):
        con.execute(f"UPDATE users SET {col} = ? WHERE email = ?", (off, a.email))
        assert c.get("/v1/deploy", headers=h(tok)).status_code == 401
        con.execute(f"UPDATE users SET {col} = ? WHERE email = ?", (on, a.email))
    con.close()
    assert c.post("/v1/deploy", content=pack(keys), headers=h(tok)).json() == {"ok": True, "version": "99.0"}
    kinds = [(x["kind"], x["ok"]) for x in c.get("/v1/admin/logins", headers=t).json()["logins"]]
    assert ("deploy", 0) in kinds and ("deploy", 1) in kinds
    assert c.get("/v1/admin/update", headers=t).json()["deploy"]["lastUsed"]


def run_deploy(tmp_path, monkeypatch, base, tok, name, data):
    """Nasazení skriptem: balík 99.0 místo verze ze zdrojáků."""
    root = tmp_path / "root"
    (root / "server/accountant_server").mkdir(parents=True)
    (root / "server/accountant_server/__init__.py").write_text('__version__ = "99.0"\n')
    monkeypatch.setattr(pack_server, "ROOT", root)
    (root / f"accountant-server-{name}-99.0.zip").write_bytes(data)
    (root / "token").write_text(f"{base}/ {tok}\n")
    pack_server.deploy(root, root / "token", wait=40)


def test_live_deploy_script(live, keys, tmp_path, monkeypatch, capsys):
    live.wait(updater.__version__)
    a = Acct("a@example.cz")
    t = h(register(live.c, a)["accessToken"])
    tok = live.c.post("/v1/admin/deploy-token", json={"authKey": crypto.b64e(a.auth)}, headers=t).json()["token"]
    base = str(live.c.base_url).rstrip("/")
    run_deploy(tmp_path, monkeypatch, base, tok, "python", pack(keys))
    out = capsys.readouterr().out
    assert "hotovo, běží 99.0" in out and tok not in out
    (tmp_path / "t2").write_text(f"http://example.cz {tok}")
    with pytest.raises(SystemExit, match="HTTPS"):
        pack_server.deploy(tmp_path, tmp_path / "t2")
    (tmp_path / "t3").write_text(f"{base} adt_spatny")
    with pytest.raises(SystemExit, match="neplatí"):
        pack_server.deploy(tmp_path, tmp_path / "t3")
