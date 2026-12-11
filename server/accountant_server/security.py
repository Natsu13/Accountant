"""Tokeny relací, TOTP (2FA) a omezení počtu pokusů — jen standardní knihovna."""
from __future__ import annotations

import base64
import hashlib
import hmac
import secrets
import struct
import threading
import time
from collections import defaultdict, deque


def sha256(data: bytes) -> bytes:
    return hashlib.sha256(data).digest()


def new_token() -> str:
    return secrets.token_urlsafe(32)


def token_hash(token: str) -> bytes:
    return sha256(token.encode())


def equal(a: bytes, b: bytes) -> bool:
    return hmac.compare_digest(a, b)


# ---------- TOTP (RFC 6238, SHA-1, 6 číslic, 30 s) ----------

def totp_secret() -> str:
    return base64.b32encode(secrets.token_bytes(20)).decode().rstrip("=")


def totp_code(secret: str, at: float | None = None, step: int = 30) -> str:
    key = base64.b32decode(secret + "=" * (-len(secret) % 8))
    counter = int((at if at is not None else time.time()) // step)
    mac = hmac.new(key, struct.pack(">Q", counter), hashlib.sha1).digest()
    off = mac[-1] & 0x0F
    num = (struct.unpack(">I", mac[off:off + 4])[0] & 0x7FFFFFFF) % 1_000_000
    return f"{num:06d}"


def totp_verify(secret: str, code: str, window: int = 1) -> bool:
    code = (code or "").strip().replace(" ", "")
    t = time.time()
    return any(hmac.compare_digest(totp_code(secret, t + i * 30), code) for i in range(-window, window + 1))


def totp_uri(secret: str, email: str, issuer: str) -> str:
    from urllib.parse import quote
    return f"otpauth://totp/{quote(issuer)}:{quote(email)}?secret={secret}&issuer={quote(issuer)}"


# ---------- omezení pokusů ----------

class RateLimiter:
    """Klouzavé okno v paměti. Na jeden proces stačí; víc instancí = každá svoje okno."""

    def __init__(self, limit: int, window_s: int):
        self.limit, self.window = limit, window_s
        self.hits: dict[str, deque] = defaultdict(deque)
        self.lock = threading.Lock()

    def allow(self, key: str) -> bool:
        t = time.monotonic()
        with self.lock:
            q = self.hits[key]
            while q and q[0] <= t - self.window:
                q.popleft()
            if len(q) >= self.limit:
                return False
            q.append(t)
            if len(self.hits) > 10000:  # úklid, ať paměť neroste
                for k in [k for k, v in self.hits.items() if not v]:
                    del self.hits[k]
            return True
