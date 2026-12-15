"""Referenční implementace šifrovacího formátu v1 (docs/crypto-format.md).

Server data nikdy nedešifruje; modul slouží ke generování testovacích vektorů, k testům a k `verify`.
"""
from __future__ import annotations

import base64
import hashlib
import os
import unicodedata

from nacl import bindings as b

VERSION = 0x01
KIND_RECORD = 0x01
KIND_WRAP = 0x02
KIND_FILE = 0x03
KIND_PUBLIC = 0x04

NONCE = 24
TAG = 16
HEADER = 2 + NONCE
CHUNK = 65536
SS_ABYTES = b.crypto_secretstream_xchacha20poly1305_ABYTES  # 17

KDF_CTX = b"acctkey1"
SUBKEY_RECORD, SUBKEY_FILE, SUBKEY_FILE_ID = 1, 2, 3

OPS_DEFAULT = 3
MEM_DEFAULT = 64 * 1024 * 1024

CROCKFORD = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
RK_PREFIX = "ACCTRK1:"


class CryptoError(ValueError):
    pass


# ---------- pomocné ----------

def b64e(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def b64d(text: str) -> bytes:
    return base64.urlsafe_b64decode(text + "=" * (-len(text) % 4))


def pad64(data: bytes) -> bytes:
    out = data + b"\x80"
    return out + b"\x00" * (-len(out) % 64)


def unpad64(data: bytes) -> bytes:
    if not data or len(data) % 64:
        raise CryptoError("bad padding")
    i = len(data) - 1
    while i >= 0 and data[i] == 0:
        i -= 1
    if i < 0 or data[i] != 0x80:
        raise CryptoError("bad padding")
    return data[:i]


# ---------- klíče ----------

def derive_password(password: str, salt: bytes, ops: int = OPS_DEFAULT, mem: int = MEM_DEFAULT) -> tuple[bytes, bytes]:
    """Vrátí (authKey, kek)."""
    pw = unicodedata.normalize("NFC", password).encode()
    out = b.crypto_pwhash_alg(64, pw, salt, ops, mem, b.crypto_pwhash_ALG_ARGON2ID13)
    return out[:32], out[32:]


def auth_hash(auth_key: bytes) -> bytes:
    """Co si server ukládá místo authKey."""
    return hashlib.sha256(auth_key).digest()


def subkey(mk: bytes, subkey_id: int) -> bytes:
    """crypto_kdf_derive_from_key (BLAKE2b se solí = id a personalizací = kontext)."""
    salt = subkey_id.to_bytes(8, "little") + bytes(8)
    person = KDF_CTX + bytes(8)
    return hashlib.blake2b(b"", digest_size=32, key=mk, salt=salt, person=person).digest()


# ---------- obálky ----------

def _seal(kind: int, key: bytes, plaintext: bytes, context: str, nonce: bytes | None) -> bytes:
    nonce = nonce or os.urandom(NONCE)
    head = bytes([VERSION, kind])
    ct = b.crypto_aead_xchacha20poly1305_ietf_encrypt(plaintext, head + context.encode(), nonce, key)
    return head + nonce + ct


def _open(kind: int, key: bytes, env: bytes, context: str) -> bytes:
    if len(env) < HEADER + TAG or env[0] != VERSION or env[1] != kind:
        raise CryptoError("bad envelope")
    try:
        return b.crypto_aead_xchacha20poly1305_ietf_decrypt(env[HEADER:], env[:2] + context.encode(), env[2:HEADER], key)
    except Exception as e:  # nacl.exceptions.CryptoError
        raise CryptoError("decrypt failed") from e


def record_context(vault: str, collection: str, uid: str) -> str:
    return f"rec:{vault}:{collection}:{uid}"


def seal_record(mk: bytes, vault: str, collection: str, uid: str, json_bytes: bytes, nonce: bytes | None = None) -> bytes:
    return _seal(KIND_RECORD, subkey(mk, SUBKEY_RECORD), pad64(json_bytes), record_context(vault, collection, uid), nonce)


def open_record(mk: bytes, vault: str, collection: str, uid: str, env: bytes) -> bytes:
    return unpad64(_open(KIND_RECORD, subkey(mk, SUBKEY_RECORD), env, record_context(vault, collection, uid)))


def wrap_key(wrapping_key: bytes, mk: bytes, purpose: str, vault: str, nonce: bytes | None = None) -> bytes:
    return _seal(KIND_WRAP, wrapping_key, mk, f"wrap:{purpose}:{vault}", nonce)


def unwrap_key(wrapping_key: bytes, env: bytes, purpose: str, vault: str) -> bytes:
    mk = _open(KIND_WRAP, wrapping_key, env, f"wrap:{purpose}:{vault}")
    if len(mk) != 32:
        raise CryptoError("bad key length")
    return mk


# ---------- soubory ----------

def file_id(mk: bytes, data: bytes) -> str:
    return hashlib.blake2b(data, digest_size=32, key=subkey(mk, SUBKEY_FILE_ID)).hexdigest()


def seal_file(mk: bytes, data: bytes) -> tuple[str, bytes]:
    fid = file_id(mk, data)
    ad = f"file:{fid}".encode()
    state = b.crypto_secretstream_xchacha20poly1305_state()
    header = b.crypto_secretstream_xchacha20poly1305_init_push(state, subkey(mk, SUBKEY_FILE))
    out = [bytes([VERSION, KIND_FILE]), header]
    chunks = [data[i:i + CHUNK] for i in range(0, len(data), CHUNK)]
    if not chunks or len(chunks[-1]) == CHUNK:
        chunks.append(b"")
    for i, c in enumerate(chunks):
        tag = (b.crypto_secretstream_xchacha20poly1305_TAG_FINAL if i == len(chunks) - 1
               else b.crypto_secretstream_xchacha20poly1305_TAG_MESSAGE)
        out.append(b.crypto_secretstream_xchacha20poly1305_push(state, c, ad, tag))
    return fid, b"".join(out)


def open_file(mk: bytes, fid: str, blob: bytes) -> bytes:
    if len(blob) < HEADER + SS_ABYTES or blob[0] != VERSION or blob[1] != KIND_FILE:
        raise CryptoError("bad file envelope")
    ad = f"file:{fid}".encode()
    state = b.crypto_secretstream_xchacha20poly1305_state()
    b.crypto_secretstream_xchacha20poly1305_init_pull(state, blob[2:HEADER], subkey(mk, SUBKEY_FILE))
    pos, out, final = HEADER, [], False
    while pos < len(blob):
        if final:
            raise CryptoError("data after final chunk")
        c = blob[pos:pos + CHUNK + SS_ABYTES]
        pos += len(c)
        try:
            msg, tag = b.crypto_secretstream_xchacha20poly1305_pull(state, c, ad)
        except Exception as e:
            raise CryptoError("decrypt failed") from e
        out.append(msg)
        final = tag == b.crypto_secretstream_xchacha20poly1305_TAG_FINAL
    if not final:
        raise CryptoError("truncated file")
    data = b"".join(out)
    if file_id(mk, data) != fid:
        raise CryptoError("file id mismatch")
    return data


# ---------- klíč pro obnovení ----------

def _b32(data: bytes) -> str:
    bits = int.from_bytes(data, "big")
    n = -(-len(data) * 8 // 5)
    bits <<= n * 5 - len(data) * 8
    return "".join(CROCKFORD[(bits >> (5 * (n - 1 - i))) & 31] for i in range(n))


def recovery_encode(rk: bytes) -> str:
    """55 znaků ve skupinách po 5 oddělených pomlčkou."""
    if len(rk) != 32:
        raise CryptoError("bad key length")
    s = _b32(rk + hashlib.blake2b(rk, digest_size=32).digest()[:2])
    return "-".join(s[i:i + 5] for i in range(0, len(s), 5))


def recovery_auth(rk: bytes) -> bytes:
    """Důkaz znalosti klíče pro obnovení (server ukládá jen auth_hash z něj)."""
    return hashlib.blake2b(b"acct-recovery-auth", digest_size=32, key=rk).digest()


def recovery_qr(rk: bytes) -> str:
    return RK_PREFIX + recovery_encode(rk).replace("-", "")


def recovery_decode(text: str) -> bytes:
    s = text.strip().upper()
    if s.startswith(RK_PREFIX):
        s = s[len(RK_PREFIX):]
    s = s.replace("-", "").replace(" ", "").replace("I", "1").replace("L", "1").replace("O", "0")
    if len(s) != 55 or any(ch not in CROCKFORD for ch in s):
        raise CryptoError("bad recovery key")
    bits = 0
    for ch in s:
        bits = (bits << 5) | CROCKFORD.index(ch)
    if bits & 0b111:
        raise CryptoError("bad recovery key")
    raw = (bits >> 3).to_bytes(34, "big")
    rk, check = raw[:32], raw[32:]
    if hashlib.blake2b(rk, digest_size=32).digest()[:2] != check:
        raise CryptoError("bad recovery key checksum")
    return rk


# ---------- kontrola serverem ----------

MIN_LEN = {KIND_RECORD: HEADER + TAG + 64, KIND_WRAP: HEADER + TAG + 32, KIND_FILE: HEADER + SS_ABYTES,
           KIND_PUBLIC: HEADER + TAG + 64}


def public_context(pid: str) -> str:
    return f"pub:{pid}"


def seal_public(key: bytes, pid: str, data: bytes, nonce: bytes | None = None) -> bytes:
    """Dokument pro veřejný odkaz: šifruje se klíčem z odkazu (ne klíčem trezoru)."""
    return _seal(KIND_PUBLIC, key, pad64(data), public_context(pid), nonce)


def open_public(key: bytes, pid: str, env: bytes) -> bytes:
    return unpad64(_open(KIND_PUBLIC, key, env, public_context(pid)))


def looks_encrypted(data: bytes, kind: int) -> bool:
    return len(data) >= MIN_LEN[kind] and data[0] == VERSION and data[1] == kind
