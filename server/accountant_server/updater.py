"""Aktualizace serveru a webu podepsaným zipem ze Správy serveru (balík dělá scripts/pack_server.py).

Zip obsahuje `update.json` (verze a SHA-256 každého souboru) a `update.sig` (podpis update.json). Přijme se jen balík
podepsaný klíčem `update_key`, ve kterém sedí všechny soubory a žádný nepřebývá.

Nainstalovaný program se nepřepisuje: nová verze se rozbalí do `data_dir/update/<složka>` a `serve` spustí server odtud.
Funguje to proto i v Dockeru, kde do programu zapisovat nejde. `serve` je dohled (supervise), server běží jako jeho
podproces; po aktualizaci skončí kódem RESTART a dohled spustí novou verzi. Když se nová verze nerozběhne, dohled se
sám vrátí k předchozí. Novější nainstalovaný program (git pull, nový image) má před starší aktualizací přednost.
"""
from __future__ import annotations

import base64
import hashlib
import io
import json
import os
import pathlib
import re
import secrets
import shutil
import signal
import subprocess
import sys
import threading
import time
import zipfile

from . import __version__
from .config import Config

SIGN_PREFIX = b"accountant-update-v1\n"
MANIFEST, SIGNATURE = "update.json", "update.sig"
MAX_ZIP = 30 * 1024 * 1024
MAX_TOTAL = 200 * 1024 * 1024
MAX_FILES = 5000
RESTART = 75            # návratový kód podprocesu: spusť mě znovu (jinou verzi)
START_TIMEOUT = 90      # do kdy se nová verze musí poprvé rozběhnout
ENV_CHILD = "ACCOUNTANT_SUPERVISED"   # složka běžící aktualizace, prázdné = nainstalovaný program
NAME_RE = re.compile(r"[A-Za-z0-9._-]+(/[A-Za-z0-9._-]+)*")
SLOT_RE = re.compile(r"v[A-Za-z0-9._-]+")


class UpdateError(Exception):
    def __init__(self, status: int, code: str, msg: str):
        super().__init__(msg)
        self.status, self.code, self.msg = status, code, msg


def vtuple(v: str) -> tuple[int, ...]:
    """1.9 < 1.10; 1.17 = 1.17.0."""
    nums = [int(x) for x in re.findall(r"\d+", v.split("-")[0])]
    while nums and nums[-1] == 0:
        nums.pop()
    return tuple(nums)


def allowed(name: str) -> bool:
    if not NAME_RE.fullmatch(name) or any(not p.strip(".") for p in name.split("/")):
        return False
    return name in ("pyproject.toml", "README.md") or name.startswith(("accountant_server/", "web/"))


class Store:
    """Uložené verze: data_dir/update/state.json = {current, previous, failed}; "" = nainstalovaný program."""

    def __init__(self, cfg: Config):
        self.dir = cfg.data_path / "update"

    def state(self) -> dict:
        try:
            s = json.loads((self.dir / "state.json").read_text(encoding="utf-8"))
        except (OSError, ValueError):
            s = {}
        return {"current": s.get("current") or "", "previous": s.get("previous"), "failed": s.get("failed"),
                "replaced": s.get("replaced")}

    def save(self, state: dict) -> None:
        self.dir.mkdir(parents=True, exist_ok=True)
        tmp = self.dir / "state.tmp"
        tmp.write_text(json.dumps(state), encoding="utf-8")
        os.replace(tmp, self.dir / "state.json")

    def version(self, slot: str) -> str | None:
        """Verze ve složce; None = složka chybí nebo je neúplná."""
        if not slot:
            return installed_version()
        if not SLOT_RE.fullmatch(slot) or not (self.dir / slot / "accountant_server" / "cli.py").is_file():
            return None
        try:
            return str(json.loads((self.dir / slot / MANIFEST).read_text(encoding="utf-8"))["version"])
        except (OSError, ValueError, KeyError):
            return None

    def usable(self, slot: str) -> bool:
        """Dá se spustit místo nainstalovaného programu (existuje a není starší)."""
        v = self.version(slot) if slot else None
        return v is not None and vtuple(v) >= vtuple(installed_version())

    def prune(self) -> None:
        s = self.state()
        for p in self.dir.glob("v*"):
            if p.is_dir() and p.name not in (s["current"], s["previous"]):
                shutil.rmtree(p, ignore_errors=True)


def installed_version() -> str:
    """Verze nainstalovaného programu (v podprocesu ji předává dohled, tam může běžet aktualizace)."""
    return os.environ.get("ACCOUNTANT_INSTALLED_VERSION") or __version__


class Updater:
    def __init__(self, cfg: Config, restart=None):
        """[restart] ukončí server tak, aby ho dohled spustil znovu; None = server neběží pod dohledem."""
        self.cfg, self.restart, self.store = cfg, restart, Store(cfg)
        self.lock = threading.Lock()

    # ---------- stav ----------

    def problems(self) -> list[str]:
        if not self.cfg.update_key.strip():
            return ["Aktualizace ze správy jsou vypnuté v konfiguraci (update_key)."]
        if self.restart is None:
            return ["Server není spuštěný příkazem „accountant-server serve“, neuměl by se po aktualizaci restartovat."]
        try:
            self.store.dir.mkdir(parents=True, exist_ok=True)
            probe = self.store.dir / "probe.tmp"
            probe.write_bytes(b"")
            probe.unlink()
        except OSError:
            return ["Server nesmí zapisovat do složky dat."]
        return []

    def require_supported(self) -> None:
        if p := self.problems():
            raise UpdateError(409, "update_unsupported", " ".join(p))

    def status(self) -> dict:
        s = self.store.state()
        prev = None
        if s["previous"] is not None and s["previous"] != running_slot():
            v = self.store.version(s["previous"])
            if v is not None and (not s["previous"] or self.store.usable(s["previous"])):
                prev = {"version": v, "replaced": s["replaced"] or 0}
        return {"target": "python", "version": __version__, "problems": self.problems(), "previous": prev, "failed": s["failed"]}

    # ---------- kontrola balíku ----------

    def stage(self, data: bytes) -> dict:
        """Ověří nahraný zip, uloží ho a vrátí, co se nainstaluje."""
        self.require_supported()
        if not data:
            raise UpdateError(400, "bad_package", "Soubor je prázdný.")
        m, _ = self.open(data)
        tmp = self.store.dir / "upload.tmp"
        try:
            tmp.write_bytes(data)
            os.replace(tmp, self.store.dir / "upload.zip")
        except OSError:
            raise UpdateError(507, "write_failed", "Balík se nepodařilo uložit.")
        return {"id": hashlib.sha256(data).hexdigest(), "version": m["version"], "built": int(m.get("built") or 0),
                "current": __version__, "files": len(m["files"])}

    def open(self, data: bytes) -> tuple[dict, dict[str, bytes]]:
        """Ověří podpis i všechny soubory balíku."""
        from nacl.exceptions import BadSignatureError
        from nacl.signing import VerifyKey

        def bad(msg: str, code: str = "bad_package") -> UpdateError:
            return UpdateError(400, code, msg)

        try:
            z = zipfile.ZipFile(io.BytesIO(data))
        except (zipfile.BadZipFile, ValueError):
            raise bad("Tohle není platný zip.")

        def read(name: str, limit: int) -> bytes:
            try:
                if z.getinfo(name).file_size > limit:
                    raise bad(f"Soubor {name} je moc velký.")
                with z.open(name) as f:
                    out = f.read(limit + 1)
            except KeyError:
                raise bad("V zipu není podepsaný balík pro tenhle server.")
            except (zipfile.BadZipFile, NotImplementedError, RuntimeError, EOFError, OSError, ValueError):
                raise bad(f"Soubor {name} nejde přečíst.")
            except Exception as e:  # zlib.error, lzma.LZMAError
                if isinstance(e, UpdateError):
                    raise
                raise bad(f"Soubor {name} nejde přečíst.")
            if len(out) > limit:
                raise bad(f"Soubor {name} je moc velký.")
            return out

        with z:
            raw = read(MANIFEST, 2 * 1024 * 1024)
            sig = read(SIGNATURE, 4096)
            # popis balíku čteme před ověřením jen kvůli srozumitelné hlášce (PHP balík má jiný druh podpisu)
            try:
                m = json.loads(raw)
            except ValueError:
                raise bad("Neplatný popis balíku.")
            if isinstance(m, dict) and m.get("target") == "php":
                raise bad("Tohle je balík pro PHP server, tady běží Python server.", "wrong_target")
            try:
                VerifyKey(base64.b64decode(self.cfg.update_key)).verify(SIGN_PREFIX + raw, base64.b64decode(sig.strip(), validate=True))
            except (BadSignatureError, ValueError, TypeError):
                raise bad("Podpis balíku nesedí. Balík nevydal správce projektu, nebo ho někdo změnil.", "bad_signature")
            if not isinstance(m, dict) or m.get("app") != "accountant" or m.get("target") != "python" \
                    or not isinstance(m.get("files"), dict) or not isinstance(m.get("version"), str) \
                    or not re.fullmatch(r"\d+(\.\d+)*(-[A-Za-z0-9.]+)?", m["version"]):
                raise bad("Neplatný popis balíku.")
            if sys.version_info[:2] < vtuple(str(m.get("python") or "3.10")):
                raise bad(f"Nová verze potřebuje Python {m['python']}, tady je {sys.version.split()[0]}.")
            if vtuple(m["version"]) < vtuple(__version__):
                raise bad(f"Balík je starší ({m['version']}) než běžící verze ({__version__}).", "older_version")
            if missing := missing_dependencies(m.get("dependencies") or []):
                raise bad("Nová verze potřebuje doinstalovat: " + ", ".join(missing) + ". Aktualizuj server ručně (git pull a pip install / docker compose build).")
            names = z.namelist()
            if len(names) > MAX_FILES or len(names) != len(set(names)) or set(names) != {*m["files"], MANIFEST, SIGNATURE}:
                raise bad("Obsah zipu neodpovídá popisu balíku.")
            files, total = {}, 0
            for name, digest in m["files"].items():
                if not allowed(name):
                    raise bad(f"Nepovolený soubor v balíku: {name}")
                body = read(name, MAX_ZIP)
                total += len(body)
                if total > MAX_TOTAL:
                    raise bad("Balík je po rozbalení moc velký.")
                if hashlib.sha256(body).hexdigest() != digest:
                    raise bad(f"Soubor {name} je poškozený.")
                if name.endswith(".py"):
                    try:
                        compile(body, name, "exec")
                    except (SyntaxError, ValueError) as e:
                        raise bad(f"Soubor {name} v tomhle Pythonu nepůjde spustit: {e}")
                files[name] = body
        for need in ("accountant_server/cli.py", "accountant_server/app.py", "web/index.html"):
            if need not in files:
                raise bad(f"V balíku chybí {need}.")
        files[MANIFEST] = raw
        return m, files

    # ---------- instalace a návrat ----------

    def install(self, ident: str) -> dict:
        """Nainstaluje dřív zkontrolovaný zip ([ident] z kontroly). Server se restartuje až po odpovědi."""
        self.require_supported()
        with self._locked():
            path = self.store.dir / "upload.zip"
            data = path.read_bytes() if path.is_file() else b""
            if not data or hashlib.sha256(data).hexdigest() != ident:
                raise UpdateError(409, "not_staged", "Nahraj balík znovu.")
            m, files = self.open(data)
            slot = f"v{m['version']}-{secrets.token_hex(4)}"
            target = self.store.dir / slot
            try:
                for name, body in files.items():
                    p = target / name
                    p.parent.mkdir(parents=True, exist_ok=True)
                    p.write_bytes(body)
                self.store.save({"current": slot, "previous": running_slot(), "replaced": int(time.time()), "failed": None})
            except OSError:
                shutil.rmtree(target, ignore_errors=True)
                raise UpdateError(507, "write_failed", "Novou verzi se nepodařilo zapsat, nic se nezměnilo.")
            path.unlink(missing_ok=True)
            self._restart_soon()
            return {"ok": True, "version": m["version"]}

    def rollback(self) -> dict:
        """Vrátí předchozí verzi; ta současná zůstane uložená, takže jde vrátit i návrat."""
        self.require_supported()
        with self._locked():
            prev = self.status()["previous"]
            if prev is None:
                raise UpdateError(409, "no_previous", "Předchozí verze není uložená.")
            s = self.store.state()
            self.store.save({"current": s["previous"], "previous": running_slot(), "replaced": int(time.time()), "failed": None})
            self._restart_soon()
            return {"ok": True, "version": prev["version"]}

    def _restart_soon(self) -> None:
        self.restarting = True
        t = threading.Timer(0.5, self.restart)  # nejdřív odejde odpověď
        t.daemon = True
        t.start()

    restarting = False

    def _locked(self):
        if self.restarting or not self.lock.acquire(blocking=False):
            raise UpdateError(409, "update_running", "Jiná aktualizace právě běží.")
        lock = self.lock

        class Held:
            def __enter__(self):
                return self

            def __exit__(self, *exc):
                lock.release()
        return Held()


def running_slot() -> str:
    """Složka aktualizace, ze které tenhle proces běží ("" = nainstalovaný program)."""
    return os.environ.get(ENV_CHILD) or ""


def missing_dependencies(deps: list) -> list[str]:
    """Knihovny, které nová verze chce a tady chybí nebo jsou starší. Aktualizace je sama neinstaluje."""
    from importlib import metadata
    out = []
    for d in deps:
        m = re.fullmatch(r"\s*([A-Za-z0-9._-]+)\s*(?:>=\s*([0-9.]+))?\s*", str(d))
        if not m:
            out.append(str(d))
            continue
        try:
            have = metadata.version(m.group(1))
        except metadata.PackageNotFoundError:
            out.append(str(d))
            continue
        if m.group(2) and vtuple(have) < vtuple(m.group(2)):
            out.append(str(d))
    return out


# ---------- dohled ----------

_CHILD = ("import sys\n"
          "d = sys.argv.pop(1)\n"
          "if d: sys.path.insert(0, d)\n"
          "from accountant_server.cli import main\n"
          "sys.exit(main(sys.argv[1:]))")


def supervised() -> bool:
    return ENV_CHILD in os.environ


def supervise(cfg: Config, args: list[str]) -> int:
    """Spouští server jako podproces a po aktualizaci ho pustí znovu v jiné verzi. [args] = argumenty příkazové řádky."""
    store = Store(cfg)
    child: subprocess.Popen | None = None
    stopping = False

    def stop(_sig, _frame):
        nonlocal stopping
        stopping = True
        if child and child.poll() is None:
            child.terminate()

    for name in ("SIGTERM", "SIGINT", "SIGBREAK"):
        if hasattr(signal, name):
            signal.signal(getattr(signal, name), stop)

    here = str(pathlib.Path(__file__).resolve().parents[1])
    while True:
        state = store.state()
        slot = state["current"]
        if slot and not store.usable(slot):
            slot = ""  # chybí, nebo je nainstalovaný program novější
        root = store.dir / slot if slot else None
        ok = root / "started.ok" if root else None
        env = {**os.environ, ENV_CHILD: slot, "ACCOUNTANT_INSTALLED_VERSION": __version__, "PYTHONIOENCODING": "utf-8"}
        if root:
            env["ACCOUNTANT_WEB_DIR"] = str(root / "web")
        # stdin = roura: když dohled skončí (i násilně), podproces to pozná a skončí taky
        child = subprocess.Popen([sys.executable, "-c", _CHILD, str(root) if root else here, *args], env=env, stdin=subprocess.PIPE)
        if stopping:
            child.terminate()
        first = ok is not None and not ok.exists()
        deadline = time.monotonic() + START_TIMEOUT
        while True:
            try:
                code = child.wait(timeout=1)
                break
            except subprocess.TimeoutExpired:
                if first and ok.exists():
                    first = False
                    store.prune()
                if first and time.monotonic() > deadline:
                    child.kill()
        if stopping:
            return 0
        if code == RESTART:
            continue
        if ok is not None and not ok.exists():
            version = store.version(slot)
            back = state["previous"] if state["previous"] and state["previous"] != slot and store.usable(state["previous"]) else ""
            print(f"VAROVÁNÍ: verze {version} se nespustila (kód {code}), vracím předchozí.", file=sys.stderr, flush=True)
            store.save({"current": back, "previous": None, "replaced": None, "failed": {"version": version, "at": int(time.time())}})
            store.prune()
            continue
        return code


def child_ready(cfg: Config) -> None:
    """Server se rozběhl: označit verzi za funkční (dohled ji pak už sám nevrací)."""
    if slot := running_slot():
        (Store(cfg).dir / slot / "started.ok").write_text("ok", encoding="ascii")


def exit_with_parent(stop) -> None:
    """Zavře server, když zmizí dohled (konec roury na stdin)."""
    def watch():
        try:
            while os.read(0, 1):  # ne sys.stdin: jeho zámek by shodil Python při ukončení
                pass
        except OSError:
            pass
        stop()
    threading.Thread(target=watch, daemon=True).start()
