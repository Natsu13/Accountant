"""Sestaví podepsané balíky serveru a webu pro nasazení (FTP i přetažení do Správy serveru).

    server/.venv/Scripts/python scripts/pack_server.py keygen    jednou: podpisové klíče mimo repozitář
    server/.venv/Scripts/python scripts/pack_server.py deploy    nahraje balík na server (token ze Správy serveru)
    server/.venv/Scripts/python scripts/pack_server.py           balíky do build/deploy/ (--build = nejdřív sestaví web)

Výsledek: accountant-server-web-<verze>.zip (PHP) a accountant-server-python-<verze>.zip (Python).
Server bere poslední commit (HEAD), web z webapp/dist. Verze = VERSION v obou serverech (musí být stejná).

Balík má v sobě update.json (verze, SHA-256 všech souborů) a update.sig (podpis update.json). PHP ověřuje RSA
(rozšíření openssl), Python Ed25519 (pynacl). Soukromé klíče jsou v ~/.accountant-update-keys
(jinam: ACCOUNTANT_UPDATE_KEYS) a do repozitáře nepatří.
"""
from __future__ import annotations

import argparse
import base64
import hashlib
import io
import json
import os
import pathlib
import re
import shutil
import subprocess
import sys
import tarfile
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[1]
SIGN_PREFIX = b"accountant-update-v1\n"
PHP_INFO = ROOT / "server-php/src/Updater.php"
PY_INFO = ROOT / "server/accountant_server/config.py"


def openssl(*args: str, data: bytes | None = None) -> bytes:
    exe = shutil.which("openssl") or r"C:\Program Files\Git\mingw64\bin\openssl.exe"
    r = subprocess.run([exe, *args], input=data, capture_output=True)
    if r.returncode:
        raise SystemExit("openssl: " + r.stderr.decode(errors="replace").strip())
    return r.stdout


def key_dir() -> pathlib.Path:
    return pathlib.Path(os.environ.get("ACCOUNTANT_UPDATE_KEYS") or pathlib.Path.home() / ".accountant-update-keys")


def keygen(d: pathlib.Path) -> tuple[str, str]:
    """Vytvoří klíče a vrátí veřejné části (PEM pro PHP, base64 pro Python). Existující nepřepíše."""
    from nacl.signing import SigningKey
    rsa, ed = d / "php-rsa.pem", d / "python-ed25519.key"
    if rsa.exists() or ed.exists():
        raise SystemExit(f"klíče už existují: {d}")
    d.mkdir(parents=True, exist_ok=True)
    os.chmod(d, 0o700)
    openssl("genpkey", "-algorithm", "RSA", "-pkeyopt", "rsa_keygen_bits:3072", "-out", str(rsa))
    ed.write_text(base64.b64encode(bytes(SigningKey.generate())).decode(), encoding="ascii")
    for p in (rsa, ed):
        os.chmod(p, 0o600)
    return public_keys(d)


def public_keys(d: pathlib.Path) -> tuple[str, str]:
    from nacl.signing import SigningKey
    pem = openssl("pkey", "-in", str(d / "php-rsa.pem"), "-pubout").decode().replace("\r", "").strip()
    ed = SigningKey(base64.b64decode((d / "python-ed25519.key").read_text()))
    return pem, base64.b64encode(bytes(ed.verify_key)).decode()


def sign(target: str, manifest: bytes, d: pathlib.Path) -> bytes:
    data = SIGN_PREFIX + manifest
    if target == "php":
        sig = openssl("dgst", "-sha256", "-sign", str(d / "php-rsa.pem"), data=data)
    else:
        from nacl.signing import SigningKey
        sig = SigningKey(base64.b64decode((d / "python-ed25519.key").read_text())).sign(data).signature
    return base64.b64encode(sig)


def package(target: str, version: str, files: dict[str, bytes], d: pathlib.Path, **info) -> bytes:
    manifest = json.dumps({"app": "accountant", "target": target, "version": version, "built": int(time.time()), **info,
                           "files": {n: hashlib.sha256(b).hexdigest() for n, b in sorted(files.items())}},
                          indent=1, ensure_ascii=False).encode()
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for name, data in [*sorted(files.items()), ("update.json", manifest), ("update.sig", sign(target, manifest, d))]:
            z.writestr(name, data)
    return buf.getvalue()


def committed(path: str) -> dict[str, bytes]:
    """Soubory složky z posledního commitu (cesty relativně k ní)."""
    # bez autocrlf: na Linuxovém hostingu mají zůstat konce řádků LF
    raw = subprocess.run(["git", "-c", "core.autocrlf=false", "archive", "--format=tar", "HEAD:" + path],
                         cwd=ROOT, capture_output=True, check=True).stdout
    with tarfile.open(fileobj=io.BytesIO(raw)) as t:
        return {m.name: t.extractfile(m).read() for m in t.getmembers() if m.isfile()}


def web() -> dict[str, bytes]:
    dist = ROOT / "webapp/dist"
    if not (dist / "index.html").exists():
        raise SystemExit("chybí webapp/dist – spusť s --build")
    return {p.relative_to(dist).as_posix(): p.read_bytes() for p in dist.rglob("*") if p.is_file()}


def version_of(files_php: dict[str, bytes], files_py: dict[str, bytes]) -> str:
    found = {
        "server-php/src/App.php": re.search(rb"const VERSION = '([^']+)'", files_php["src/App.php"]),
        "server/accountant_server/__init__.py": re.search(rb'__version__ = "([^"]+)"', files_py["accountant_server/__init__.py"]),
        "server/pyproject.toml": re.search(rb'(?m)^version = "([^"]+)"', files_py["pyproject.toml"]),
    }
    vals = {k: m.group(1).decode() if m else "?" for k, m in found.items()}
    if len(set(vals.values())) != 1:
        raise SystemExit(f"verze se liší: {vals}")
    return next(iter(vals.values()))


def pack(out: pathlib.Path) -> None:
    d = key_dir()
    pem, ed = public_keys(d)
    if pem not in PHP_INFO.read_text(encoding="utf-8") or ed not in PY_INFO.read_text(encoding="utf-8"):
        raise SystemExit(f"veřejné klíče v serverech nepatří ke klíčům v {d}")
    dirty = subprocess.run(["git", "status", "--porcelain", "server", "server-php", "webapp", "shared"], cwd=ROOT,
                           capture_output=True, text=True, check=True).stdout.strip()
    if dirty:
        raise SystemExit("nejdřív commitni změny:\n" + dirty)
    php = {n: b for n, b in committed("server-php").items() if not n.startswith("tests/") and n != ".gitignore"}
    py = {n: b for n, b in committed("server").items() if n.startswith("accountant_server/") or n in ("pyproject.toml", "README.md")}
    version = version_of(php, py)
    dist = web()
    php |= {f"public/{n}": b for n, b in dist.items()}
    deps = re.search(rb"(?m)^dependencies = (\[.*\])", py["pyproject.toml"])
    py |= {f"web/{n}": b for n, b in dist.items()}
    out.mkdir(parents=True, exist_ok=True)
    for name, data in ((f"accountant-server-web-{version}.zip", package("php", version, php, d, php="8.1")),
                       (f"accountant-server-python-{version}.zip",
                        package("python", version, py, d, python="3.10", dependencies=json.loads(deps.group(1))))):
        (out / name).write_bytes(data)
        print(f"{out / name}  {len(data)} B")


class NoRedirect(urllib.request.HTTPRedirectHandler):
    """Přesměrování by poslalo token jinam."""

    def redirect_request(self, *args):
        return None


def deploy(out: pathlib.Path, credentials: pathlib.Path, wait: float = 120) -> None:
    """Nahraje balík běžící verze zdrojáků na server a počká, až v ní naběhne. [credentials] = řádek „adresa token“."""
    if not credentials.is_file():
        raise SystemExit(f"chybí {credentials} – vytvoř ve Správě serveru token pro nasazení a ulož ho sem")
    parts = credentials.read_text(encoding="utf-8-sig").split()
    if len(parts) != 2:
        raise SystemExit(f"{credentials}: čekám jeden řádek „adresa token“")
    base, token = parts[0].rstrip("/"), parts[1]
    u = urllib.parse.urlsplit(base)
    if u.scheme != "https" and u.hostname not in ("127.0.0.1", "localhost"):
        raise SystemExit("token se posílá jen přes HTTPS")
    opener = urllib.request.build_opener(NoRedirect)

    def call(data: bytes | None = None) -> dict:
        req = urllib.request.Request(base + "/v1/deploy", data=data, headers={
            "Authorization": "Bearer " + token, "Content-Type": "application/octet-stream", "User-Agent": "accountant-deploy"})
        with opener.open(req, timeout=120) as r:
            return json.loads(r.read())

    def explain(e: urllib.error.HTTPError) -> str:
        try:
            return json.loads(e.read())["message"]
        except (ValueError, KeyError, TypeError):
            return f"HTTP {e.code}"

    try:
        st = call()
        if st["problems"]:
            raise SystemExit("server aktualizovat nejde: " + " ".join(st["problems"]))
        version = re.search(r'"([^"]+)"', (ROOT / "server/accountant_server/__init__.py").read_text(encoding="utf-8")).group(1)
        path = out / f"accountant-server-{'web' if st['target'] == 'php' else 'python'}-{version}.zip"
        if not path.is_file():
            raise SystemExit(f"chybí {path} – nejdřív ho sestav")
        print(f"{base}: {st['version']} → {version}")
        call(path.read_bytes())
    except urllib.error.HTTPError as e:
        raise SystemExit("server balík nepřijal: " + explain(e))
    except urllib.error.URLError as e:
        raise SystemExit(f"server není dostupný: {e.reason}")
    end = time.monotonic() + wait
    while time.monotonic() < end:
        time.sleep(1)
        try:
            st = call()
        except (OSError, ValueError):  # restartuje se
            continue
        if st["failed"]:
            raise SystemExit(f"verze {st['failed']['version']} se nespustila, běží dál {st['version']}")
        if st["version"] == version:
            print(f"hotovo, běží {version}")
            return
    raise SystemExit("server v nové verzi nenaběhl – zkontroluj ho")


def build_web() -> None:
    gradle = str(ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew"))
    npm = shutil.which("npm") or "npm"
    subprocess.run([gradle, "-q", ":shared:jsBrowserProductionLibraryDistribution"], cwd=ROOT, check=True)
    subprocess.run([npm, "run", "build"], cwd=ROOT / "webapp", check=True)


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("cmd", nargs="?", choices=("pack", "keygen", "deploy"), default="pack")
    ap.add_argument("--build", action="store_true", help="nejdřív sestavit web")
    ap.add_argument("--out", type=pathlib.Path, default=ROOT / "build/deploy")
    a = ap.parse_args()
    if a.cmd == "keygen":
        pem, ed = keygen(key_dir())
        print(f"Soukromé klíče: {key_dir()} – zálohuj je a nikomu nedávej.\n\n"
              f"Updater.php PUBLIC_KEY:\n{pem}\n\nconfig.py UPDATE_KEY:\n{ed}")
        return
    if a.cmd == "deploy":
        deploy(a.out, key_dir() / "deploy-token.txt")
        return
    if a.build:
        build_web()
    pack(a.out)


if __name__ == "__main__":
    for s in (sys.stdout, sys.stderr):
        s.reconfigure(encoding="utf-8")
    main()
