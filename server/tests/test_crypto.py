import json
import pathlib

import pytest

from accountant_server import crypto as c

V = json.loads((pathlib.Path(__file__).resolve().parents[2] / "docs" / "crypto-vectors-v1.json").read_text("utf-8"))
MK = bytes.fromhex(V["mk"])
VAULT = V["vault"]


def test_password():
    p = V["password"]
    auth, kek = c.derive_password(p["password"], bytes.fromhex(p["salt"]), p["ops"], p["mem"])
    assert auth.hex() == p["authKey"] and kek.hex() == p["kek"]
    assert c.auth_hash(auth).hex() == p["authHash"]


def test_wraps():
    kek = bytes.fromhex(V["password"]["kek"])
    env = c.wrap_key(kek, MK, "password", VAULT, bytes.fromhex(V["wrapPassword"]["nonce"]))
    assert env.hex() == V["wrapPassword"]["envelope"]
    assert c.unwrap_key(kek, env, "password", VAULT) == MK
    with pytest.raises(c.CryptoError):
        c.unwrap_key(kek, env, "recovery", VAULT)
    rk = bytes.fromhex(V["wrapRecovery"]["rk"])
    assert c.unwrap_key(rk, bytes.fromhex(V["wrapRecovery"]["envelope"]), "recovery", VAULT) == MK


def test_record_and_tamper():
    r = V["record"]
    env = bytes.fromhex(r["envelope"])
    assert c.seal_record(MK, VAULT, r["collection"], r["uid"], r["json"].encode(), bytes.fromhex(r["nonce"])) == env
    assert c.open_record(MK, VAULT, r["collection"], r["uid"], env).decode() == r["json"]
    with pytest.raises(c.CryptoError):
        c.open_record(MK, VAULT, r["collection"], "jine-uid", env)
    bad = bytearray(env); bad[-1] ^= 1
    with pytest.raises(c.CryptoError):
        c.open_record(MK, VAULT, r["collection"], r["uid"], bytes(bad))


def test_files():
    f = V["files"][0]
    assert c.open_file(MK, f["fileId"], bytes.fromhex(f["blob"])) == bytes.fromhex(f["plaintext"])
    with pytest.raises(c.CryptoError):
        c.open_file(MK, f["fileId"], bytes.fromhex(f["blob"])[:-17])  # bez FINAL bloku
    big = bytes(i % 251 for i in range(V["files"][1]["length"]))
    fid, blob = c.seal_file(MK, big)
    assert fid == V["files"][1]["fileId"] and c.open_file(MK, fid, blob) == big
    fid, blob = c.seal_file(MK, b"")
    assert c.open_file(MK, fid, blob) == b""


def test_recovery_key():
    r = V["recoveryKey"]
    rk = bytes.fromhex(r["rk"])
    assert c.recovery_encode(rk) == r["text"] and c.recovery_qr(rk) == r["qr"]
    assert c.recovery_decode(r["text"].lower().replace("1", "l").replace("0", "o")) == rk
    assert c.recovery_decode(r["qr"]) == rk
    assert c.recovery_auth(rk).hex() == r["recoveryAuth"]
    wrong = list(r["text"]); wrong[0] = "Z" if wrong[0] != "Z" else "Y"
    with pytest.raises(c.CryptoError):
        c.recovery_decode("".join(wrong))


def test_pad_and_verify():
    for p in V["pad64"]:
        assert c.pad64(bytes.fromhex(p["in"])).hex() == p["out"]
        assert c.unpad64(bytes.fromhex(p["out"])).hex() == p["in"]
    assert c.looks_encrypted(bytes.fromhex(V["record"]["envelope"]), c.KIND_RECORD)
    assert not c.looks_encrypted(b'{"amount": 1}' + bytes(200), c.KIND_RECORD)
