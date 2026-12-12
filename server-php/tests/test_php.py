"""Stejné testy API jako u Python serveru (server/tests/test_api.py), ale proti PHP serveru přes `php -S`.

Spuštění (z adresáře server/, kde je .venv s pytestem):
    .venv/Scripts/python -m pytest -q ../server-php/tests
PHP musí mít pdo_sqlite a mbstring (php.ini nebo PHP_ARGS="-d extension=pdo_sqlite").
"""
import os
import shlex
import socket
import subprocess
import sys
import time
from pathlib import Path

import httpx
import pytest

SERVER = Path(__file__).resolve().parents[2] / "server"
sys.path.insert(0, str(SERVER))
sys.path.insert(0, str(SERVER / "tests"))

import test_api  # noqa: E402
from accountant_server.config import Config  # noqa: E402

PUBLIC = Path(__file__).resolve().parents[1] / "public"
PHP = os.environ.get("PHP", "php")
PHP_ARGS = shlex.split(os.environ.get("PHP_ARGS", "-d extension=pdo_sqlite"))
procs: list[subprocess.Popen] = []


def free_port() -> int:
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


def make(tmp_path, **kw):
    cfg = Config(data_dir=str(tmp_path / "data"), **kw)
    env = {**os.environ, "ACCOUNTANT_CONFIG": str(tmp_path / "none.php"), "ACCOUNTANT_DATA_DIR": cfg.data_dir,
           "PHP_CLI_SERVER_WORKERS": "1"}
    for k, v in kw.items():
        env["ACCOUNTANT_" + k.upper()] = ("1" if v else "0") if isinstance(v, bool) else str(v)
    port = free_port()
    p = subprocess.Popen([PHP, *PHP_ARGS, "-S", f"127.0.0.1:{port}", "-t", str(PUBLIC), str(PUBLIC / "index.php")],
                         env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    procs.append(p)
    client = httpx.Client(base_url=f"http://127.0.0.1:{port}", timeout=30)
    for _ in range(100):
        try:
            client.get("/v1/health")
            break
        except httpx.TransportError:
            time.sleep(0.05)
    return cfg, client


@pytest.fixture(autouse=True)
def php_server(monkeypatch):
    monkeypatch.setattr(test_api, "make", make)
    yield
    while procs:
        procs.pop().kill()


# všechny testy API kromě těch, které testují jen Python (db.init)
for _name in dir(test_api):
    if _name.startswith("test_") and _name != "test_first_user_becomes_admin_on_old_db":
        globals()[_name] = getattr(test_api, _name)


def test_php_first_user_becomes_admin_on_old_db(tmp_path):
    cfg, c = make(tmp_path, mode="multi", registration="open")
    test_api.register(c, test_api.Acct("a@example.cz"))
    from accountant_server import db
    con = db.connect(cfg)
    con.execute("UPDATE users SET is_admin = 0")
    con.close()
    t = c.post("/v1/auth/login", json={"email": "a@example.cz", "authKey": test_api.crypto.b64e(b"x" * 32)})
    assert t.status_code == 401  # libovolný požadavek PHP serveru projde inicializací
    con = db.connect(cfg)
    assert con.execute("SELECT is_admin FROM users WHERE email = 'a@example.cz'").fetchone()[0] == 1


def test_php_web_and_well_known(tmp_path):
    _, c = make(tmp_path)
    wk = c.get("/.well-known/accountant").json()
    assert wk["app"] == "accountant" and wk["impl"] == "php" and wk["files"] is True and wk["registration"] == "open"
    assert c.get("/v1/nic").json()["error"] == "not_found"
    assert c.delete("/v1/health").status_code == 405
