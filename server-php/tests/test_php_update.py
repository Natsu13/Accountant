"""Aktualizace PHP serveru podepsaným zipem. Server běží z kopie, aby test nepřepsal repozitář."""
import hashlib
import json
import os
import shutil
import subprocess
import sys
import time
from pathlib import Path

import httpx
import pytest

HERE = Path(__file__).resolve()
sys.path.insert(0, str(HERE.parent))
sys.path.insert(0, str(HERE.parents[2] / "server/tests"))
from test_php import PHP, PHP_ARGS, free_port  # noqa: E402
from test_update import check, deploy_checks, edit, keys, run_deploy  # noqa: E402,F401
import pack_server  # noqa: E402
from accountant_server import crypto  # noqa: E402
from accountant_server import __version__ as BASE  # noqa: E402
from test_api import Acct, h, register  # noqa: E402

SRC = HERE.parents[1]


def files(version="99.0", asset="b") -> dict[str, bytes]:
    f = {p.relative_to(SRC).as_posix(): p.read_bytes() for d in ("src", "public") for p in (SRC / d).rglob("*") if p.is_file()}
    f["src/App.php"] = f["src/App.php"].replace(f"VERSION = '{BASE}'".encode(), f"VERSION = '{version}'".encode())
    f["public/index.php"] += f"\n// {version}\n".encode()
    return {**f, ".htaccess": (SRC / ".htaccess").read_bytes(), "data/.htaccess": b"z balicku", "public/index.html": f"web {version}".encode(),
            f"public/assets/{asset}.js": asset.encode()}


def pack(keys, version="99.0", f=None, **info):
    return pack_server.package("php", version, f if f is not None else files(version), keys[0], **info)


@pytest.fixture
def srv(tmp_path, keys):
    root = tmp_path / "app"
    shutil.copytree(SRC, root, ignore=lambda d, names: {"tests", "data", "config.php"} & set(names))
    (root / "public/index.html").write_text("web puvodni")
    pem = keys[1]
    (root / "config.php").write_text(f"<?php return ['mode' => 'multi', 'registration' => 'open', 'update_key' => '{pem}'];")
    port = free_port()
    env = {k: v for k, v in os.environ.items() if not k.startswith("ACCOUNTANT_")}
    p = subprocess.Popen([PHP, *PHP_ARGS, "-S", f"127.0.0.1:{port}", "-t", str(root / "public"), str(root / "public/index.php")],
                         env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    c = httpx.Client(base_url=f"http://127.0.0.1:{port}", timeout=30)
    for _ in range(100):
        try:
            c.get("/v1/health")
            break
        except httpx.TransportError:
            time.sleep(0.05)
    a = Acct("admin@example.cz")
    t = h(register(c, a)["accessToken"])
    yield root, c, a, t
    c.close()
    p.kill()
    p.wait()


def version(c):
    return c.get("/.well-known/accountant").json()["version"]


def install(c, a, t, data):
    r = check(c, t, data)
    assert r.status_code == 200, r.text
    return c.post("/v1/admin/update/install", json={"id": r.json()["id"], "authKey": crypto.b64e(a.auth)}, headers=t)


def test_install_and_rollback(srv, keys):
    root, c, a, t = srv
    st = c.get("/v1/admin/update", headers=t).json()
    assert st == {"target": "php", "version": BASE, "problems": [], "previous": None, "failed": None, "deploy": None}
    config = (root / "config.php").read_bytes()
    (root / "public/moje.txt").write_text("vlastni soubor")

    assert install(c, a, t, pack(keys, "99.0", files("99.0", "stary"))).json() == {"ok": True, "version": "99.0"}
    assert version(c) == "99.0" and c.get("/").text == "web 99.0"
    assert c.get("/v1/account", headers=t).json()["email"] == a.email
    assert (root / "config.php").read_bytes() == config and (root / "public/moje.txt").exists()
    assert not (root / "data/.htaccess").exists()  # na data se nesahá

    assert install(c, a, t, pack(keys, "99.1", files("99.1", "novy"))).status_code == 200
    assert version(c) == "99.1"
    assert (root / "public/assets/novy.js").exists() and not (root / "public/assets/stary.js").exists()
    assert not list(root.rglob("*.upd"))
    assert "// 99.1" in (root / "public/index.php").read_text(encoding="utf-8")

    auth = {"authKey": crypto.b64e(a.auth)}
    assert c.get("/v1/admin/update", headers=t).json()["previous"]["version"] == "99.0"
    assert c.post("/v1/admin/update/rollback", json=auth, headers=t).json()["version"] == "99.0"
    assert version(c) == "99.0" and c.get("/").text == "web 99.0"
    assert (root / "public/assets/stary.js").exists() and not (root / "public/assets/novy.js").exists()
    assert c.post("/v1/admin/update/rollback", json=auth, headers=t).json()["version"] == "99.1"  # návrat návratu
    assert version(c) == "99.1" and (root / "public/assets/novy.js").exists()


def test_rejects(srv, keys, tmp_path):
    root, c, a, t = srv
    good = pack(keys)
    foreign = tmp_path / "foreign"
    pack_server.keygen(foreign)

    def swap(name, data):
        return lambda z: z.__setitem__(name, data)

    def rebadge(z):
        m = json.loads(z["update.json"])
        z["src/App.php"] = b"<?php"
        m["files"]["src/App.php"] = hashlib.sha256(b"<?php").hexdigest()
        z["update.json"] = json.dumps(m).encode()

    cases = {
        "bad_signature": [pack_server.package("php", "99.0", files(), foreign), edit(good, rebadge), edit(good, swap("update.sig", b"AAAA"))],
        "wrong_target": [pack_server.package("python", "99.0", {"web/index.html": b""}, keys[0])],
        "older_version": [pack(keys, "0.1")],
        "bad_package": [b"", b"neni zip", edit(good, swap("public/x.php", b"navic")), edit(good, swap("src/App.php", b"zlo")),
                        edit(good, lambda z: z.pop("src/App.php")), edit(good, lambda z: z.pop("update.sig")),
                        *(pack(keys, f=files() | {n: b"x"}) for n in ("config.php", "public/../config.php", "data/x.php", "../x", "/x", "src\\x")),
                        pack(keys, f=files() | {"src/Bad.php": b"<?php function ("}), pack(keys, php="99.0")],
    }
    for code, datas in cases.items():
        for i, d in enumerate(datas):
            r = check(c, t, d)
            assert (r.status_code, r.json()["error"]) == (400, code), (code, i, r.text)

    ident = check(c, t, good).json()["id"]
    for body, err in (({"id": ident, "authKey": crypto.b64e(b"x" * 32)}, "bad_password"), ({"id": "0" * 64, "authKey": crypto.b64e(a.auth)}, "not_staged")):
        assert c.post("/v1/admin/update/install", json=body, headers=t).json()["error"] == err
    other = h(register(c, Acct("jiny@example.cz"))["accessToken"])
    assert c.get("/v1/admin/update", headers=other).status_code == 403
    assert check(c, other, good).status_code == 403
    assert version(c) == BASE and not (root / "update.json").exists()


def test_failed_write_keeps_old_version(srv, keys):
    root, c, a, t = srv
    # na místě nového souboru je složka: přejmenování uprostřed výměny selže a vše se musí vrátit
    (root / "public/assets/b.js").mkdir(parents=True)
    before = {p: p.read_bytes() for d in ("src", "public") for p in (root / d).rglob("*") if p.is_file()}
    r = install(c, a, t, pack(keys))
    assert r.status_code == 500 and r.json()["error"] == "write_failed"
    assert version(c) == BASE and c.get("/").text == "web puvodni"
    assert before == {p: p.read_bytes() for d in ("src", "public") for p in (root / d).rglob("*") if p.is_file()}


def test_deploy_token(srv, keys, tmp_path, monkeypatch, capsys):
    _, c, a, t = srv
    pack_server.keygen(tmp_path / "foreign")
    tok = deploy_checks(c, a, t, pack(keys), pack_server.package("php", "99.0", files(), tmp_path / "foreign"))
    run_deploy(tmp_path, monkeypatch, str(c.base_url).rstrip("/"), tok, "web", pack(keys))
    assert "hotovo, běží 99.0" in capsys.readouterr().out and version(c) == "99.0"
    kinds = [(x["kind"], x["ok"]) for x in c.get("/v1/admin/logins", headers=t).json()["logins"]]
    assert ("deploy", 0) in kinds and ("deploy", 1) in kinds
