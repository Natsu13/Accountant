"""Generuje docs/crypto-vectors-v1.json. Spuštění: python -m accountant_server.vectors"""
import json
import pathlib

from . import crypto as c

OUT = pathlib.Path(__file__).resolve().parents[2] / "docs" / "crypto-vectors-v1.json"


def h(x: bytes) -> str:
    return x.hex()


def build() -> dict:
    vault = "7f1c2a9e-3b4d-4e5f-8a6b-0c1d2e3f4a5b"
    mk = bytes(range(32))
    salt = bytes(range(100, 116))
    auth, kek = c.derive_password("Heslo s háčky ✓", salt)
    rk = bytes(range(200, 232))
    rec_json = '{"amount":-129.9,"title":"Nákup","uid":"0100e617-8985-485d-8674-7e74f4aad891"}'.encode()
    small = "účtenka".encode() * 3
    big = bytes(i % 251 for i in range(c.CHUNK * 2 + 1000))
    fid_small, blob_small = c.seal_file(mk, small)
    fid_big, blob_big = c.seal_file(mk, big)
    return {
        "format": 1,
        "vault": vault,
        "password": {"password": "Heslo s háčky ✓", "salt": h(salt), "ops": c.OPS_DEFAULT, "mem": c.MEM_DEFAULT,
                     "authKey": h(auth), "kek": h(kek), "authHash": h(c.auth_hash(auth))},
        "mk": h(mk),
        "subkeys": {"record": h(c.subkey(mk, 1)), "file": h(c.subkey(mk, 2)), "fileId": h(c.subkey(mk, 3))},
        "wrapPassword": {"nonce": h(bytes(24)), "envelope": h(c.wrap_key(kek, mk, "password", vault, bytes(24)))},
        "wrapRecovery": {"rk": h(rk), "nonce": h(bytes([1]) * 24),
                         "envelope": h(c.wrap_key(rk, mk, "recovery", vault, bytes([1]) * 24))},
        "recoveryKey": {"rk": h(rk), "text": c.recovery_encode(rk), "qr": c.recovery_qr(rk),
                        "recoveryAuth": h(c.recovery_auth(rk))},
        "record": {"collection": "transactions", "uid": "0100e617-8985-485d-8674-7e74f4aad891",
                   "json": rec_json.decode(), "nonce": h(bytes([2]) * 24),
                   "envelope": h(c.seal_record(mk, vault, "transactions", "0100e617-8985-485d-8674-7e74f4aad891",
                                               rec_json, bytes([2]) * 24))},
        "pad64": [{"in": h(x), "out": h(c.pad64(x))} for x in (b"", b"a" * 63, b"b" * 64)],
        # soubory mají náhodnou hlavičku → vektor ověřuje jen dešifrování
        "files": [
            {"plaintext": h(small), "fileId": fid_small, "blob": h(blob_small)},
            {"plaintextPattern": "i % 251", "length": len(big), "fileId": fid_big, "blobSha256": __import__("hashlib").sha256(blob_big).hexdigest()},
        ],
    }


if __name__ == "__main__":
    OUT.write_text(json.dumps(build(), ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("written", OUT)
