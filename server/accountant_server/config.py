"""Konfigurace serveru: soubor TOML + přepis proměnnými prostředí ACCOUNTANT_<KLÍČ>."""
from __future__ import annotations

import os
import pathlib
import secrets
import tomllib
from dataclasses import dataclass, field, fields

MODES = ("single", "multi")
# Veřejný klíč vydavatele pro aktualizace ze Správy serveru (updater.py, scripts/pack_server.py)
UPDATE_KEY = "jgYPzxgBfbf4m+QVIyWJleT82cISTY1wyz+9fscMYow="
REGISTRATION = ("open", "invite", "closed")


@dataclass
class Config:
    name: str = "Accountant server"
    mode: str = "single"                 # single = jeden vlastník, multi = víc uživatelů
    registration: str = "invite"         # jen pro multi: open / invite / closed
    data_dir: str = "./data"
    host: str = "127.0.0.1"
    port: int = 8765
    tls_cert: str = ""                   # cesta k certifikátu, jinak HTTPS řeší reverzní proxy
    tls_key: str = ""
    trust_proxy: bool = False            # brát X-Forwarded-For/Proto od reverzní proxy
    max_upload_mb: int = 25
    files_enabled: bool = True           # False = jen data, bez nahrávání souborů (účtenky, přílohy)
    default_quota_mb: int = 2048         # 0 = bez limitu
    min_app_version: int = 0
    web_clients: list[str] = field(default_factory=lambda: ["web"])
    web_dir: str = ""                    # složka se sestaveným webem (webapp/dist) → servíruje se na /
    access_ttl_s: int = 3600
    refresh_ttl_days: int = 90
    tombstone_days: int = 90
    update_key: str = UPDATE_KEY         # čí balíky jde nainstalovat ze správy; "" = aktualizace ze správy vypnuté

    @property
    def data_path(self) -> pathlib.Path:
        return pathlib.Path(self.data_dir).resolve()

    @property
    def db_path(self) -> pathlib.Path:
        return self.data_path / "accountant.db"

    @property
    def blob_path(self) -> pathlib.Path:
        return self.data_path / "blobs"

    def secret(self) -> bytes:
        """Tajemství serveru (falešné soli pro neexistující účty). Vznikne při prvním spuštění."""
        p = self.data_path / "server.secret"
        if not p.exists():
            self.data_path.mkdir(parents=True, exist_ok=True)
            p.write_bytes(secrets.token_bytes(32))
            try:
                os.chmod(p, 0o600)
            except OSError:
                pass
        return p.read_bytes()

    def validate(self) -> None:
        if self.mode not in MODES:
            raise ValueError(f"mode musí být {MODES}")
        if self.registration not in REGISTRATION:
            raise ValueError(f"registration musí být {REGISTRATION}")


def load(path: str | None = None) -> Config:
    data: dict = {}
    path = path or os.environ.get("ACCOUNTANT_CONFIG")
    if path and pathlib.Path(path).exists():
        with open(path, "rb") as f:
            data = tomllib.load(f).get("server", {})
    cfg = Config()
    for f in fields(Config):
        env = os.environ.get("ACCOUNTANT_" + f.name.upper())
        val = data.get(f.name)
        if env is not None:
            if f.type in ("int", int):
                val = int(env)
            elif f.type in ("bool", bool):
                val = env.lower() in ("1", "true", "yes")
            elif f.name == "web_clients":
                val = [x.strip() for x in env.split(",") if x.strip()]
            else:
                val = env
        if val is not None:
            setattr(cfg, f.name, val)
    cfg.validate()
    return cfg


EXAMPLE = """\
[server]
name = "Accountant server"
# single = server pro jednoho člověka (první registrace = vlastník, pak se zavře)
# multi  = víc lidí; registration = "open" | "invite" | "closed"
mode = "single"
registration = "invite"
data_dir = "./data"
host = "127.0.0.1"
port = 8765
# HTTPS: buď cesty k certifikátu, nebo reverzní proxy (Caddy/nginx) + trust_proxy = true
tls_cert = ""
tls_key = ""
trust_proxy = false
max_upload_mb = 25
# false = server přijímá jen data, ne soubory (fotky účtenek, přílohy); jde změnit i ve Správě serveru
files_enabled = true
default_quota_mb = 2048
web_clients = ["web"]
# aktualizace zipem ze Správy serveru: "" = vypnout (jinak platí klíč vydavatele, viz README)
# update_key = ""
"""
