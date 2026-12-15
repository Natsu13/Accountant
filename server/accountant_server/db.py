"""SQLite úložiště. Server ukládá jen šifrované balíčky, hashe a metadata potřebná k synchronizaci."""
from __future__ import annotations

import sqlite3
import time
from contextlib import contextmanager

from .config import Config

SCHEMA = """
CREATE TABLE IF NOT EXISTS users (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    email TEXT NOT NULL UNIQUE COLLATE NOCASE,
    auth_hash BLOB NOT NULL,
    kdf TEXT NOT NULL,                     -- JSON {alg, ops, mem, salt}
    recovery_hash BLOB,
    totp_secret TEXT,
    totp_enabled INTEGER NOT NULL DEFAULT 0,
    is_admin INTEGER NOT NULL DEFAULT 0,
    blocked INTEGER NOT NULL DEFAULT 0,
    quota_mb INTEGER,                      -- NULL = výchozí z konfigurace
    created INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS vaults (
    id TEXT PRIMARY KEY,
    seq INTEGER NOT NULL DEFAULT 0,
    used_bytes INTEGER NOT NULL DEFAULT 0,
    purged_seq INTEGER NOT NULL DEFAULT 0, -- smazané záznamy se seq <= purged_seq už server nedrží
    created INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS members (
    vault_id TEXT NOT NULL REFERENCES vaults(id) ON DELETE CASCADE,
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    role TEXT NOT NULL DEFAULT 'owner',
    wrap_password BLOB NOT NULL,
    wrap_recovery BLOB,
    PRIMARY KEY (vault_id, user_id)
);
CREATE TABLE IF NOT EXISTS sessions (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    device TEXT NOT NULL,
    access_hash BLOB NOT NULL UNIQUE,
    access_exp INTEGER NOT NULL,
    refresh_hash BLOB NOT NULL UNIQUE,
    refresh_exp INTEGER NOT NULL,
    scope TEXT NOT NULL DEFAULT 'full',    -- full / recovery (jen změna hesla)
    created INTEGER NOT NULL,
    last_seen INTEGER NOT NULL,
    ip TEXT
);
CREATE TABLE IF NOT EXISTS records (
    vault_id TEXT NOT NULL REFERENCES vaults(id) ON DELETE CASCADE,
    collection TEXT NOT NULL,
    uid TEXT NOT NULL,
    seq INTEGER NOT NULL,
    deleted INTEGER NOT NULL DEFAULT 0,
    data BLOB,
    updated INTEGER NOT NULL,
    PRIMARY KEY (vault_id, collection, uid)
);
CREATE INDEX IF NOT EXISTS records_seq ON records (vault_id, seq);
CREATE TABLE IF NOT EXISTS blobs (
    vault_id TEXT NOT NULL REFERENCES vaults(id) ON DELETE CASCADE,
    id TEXT NOT NULL,
    size INTEGER NOT NULL,
    created INTEGER NOT NULL,
    PRIMARY KEY (vault_id, id)
);
CREATE TABLE IF NOT EXISTS invites (
    code_hash BLOB PRIMARY KEY,
    note TEXT,
    created INTEGER NOT NULL,
    expires INTEGER NOT NULL,
    used_by INTEGER
);
CREATE TABLE IF NOT EXISTS login_log (
    user_id INTEGER, ts INTEGER NOT NULL, ip TEXT, ok INTEGER NOT NULL, kind TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS server_settings (  -- nastavení z administrace (oznámení, registrace)
    key TEXT PRIMARY KEY, value TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS public_docs (  -- veřejné odkazy (faktury): šifrované klíčem, který je jen v odkazu
    id TEXT PRIMARY KEY,
    vault_id TEXT NOT NULL REFERENCES vaults(id) ON DELETE CASCADE,
    data BLOB NOT NULL,
    expires INTEGER,
    updated INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS public_docs_vault ON public_docs (vault_id);
"""


def now() -> int:
    return int(time.time())


def connect(cfg: Config) -> sqlite3.Connection:
    cfg.data_path.mkdir(parents=True, exist_ok=True)
    con = sqlite3.connect(cfg.db_path, timeout=30, isolation_level=None, check_same_thread=False)
    con.row_factory = sqlite3.Row
    con.execute("PRAGMA journal_mode=WAL")
    con.execute("PRAGMA foreign_keys=ON")
    con.execute("PRAGMA synchronous=NORMAL")
    return con


def init(cfg: Config) -> None:
    con = connect(cfg)
    con.executescript(SCHEMA)
    # Server bez admina (starší databáze): admin je první uživatel
    if not con.execute("SELECT 1 FROM users WHERE is_admin = 1").fetchone():
        con.execute("UPDATE users SET is_admin = 1 WHERE id = (SELECT MIN(id) FROM users)")
    con.close()


@contextmanager
def tx(con: sqlite3.Connection):
    """Zápisová transakce (BEGIN IMMEDIATE = pořadí seq bez kolizí)."""
    con.execute("BEGIN IMMEDIATE")
    try:
        yield con
        con.execute("COMMIT")
    except BaseException:
        con.execute("ROLLBACK")
        raise
