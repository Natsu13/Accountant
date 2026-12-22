<?php
declare(strict_types=1);

namespace Accountant;

/**
 * Aktualizace serveru a webu podepsaným zipem ze Správy serveru (návod v README, balík dělá scripts/pack_server.py).
 *
 * Zip obsahuje `update.json` (verze a SHA-256 každého souboru) a `update.sig` (podpis update.json). Přijme se jen
 * balík podepsaný klíčem [Config::$update_key], ve kterém sedí všechny soubory a žádný nepřebývá. `config.php` a data
 * se nikdy nemění. Předchozí verze zůstává v data/update/previous, takže jde vrátit.
 */
final class Updater
{
    /** Veřejný klíč vydavatele; soukromý má jen on. Vlastní klíč jde nastavit volbou `update_key`. */
    public const PUBLIC_KEY = <<<'PEM'
-----BEGIN PUBLIC KEY-----
MIIBojANBgkqhkiG9w0BAQEFAAOCAY8AMIIBigKCAYEA3ZNeXbzG3dwGtSSp//3/
Ue1yc8l+ibfw6j/4OjMtuMcc/HB3c5JJ2omLhTWzCy5STXx/4CAEKdSv8pnNxYyx
E9ITmHb1Ia/Fu5EYNHTtVSWlubHTwqTxb2Z+If5uOKIpPtLPb0seLixzQ4Ss1roN
DXRz3IcOHWvaB3VbQlW77qt4hoVqAlEZtlIvQBFarcuJOrXzWqiOOB8s2fiVEpfA
+DflGnRobRkyHGeQBkwXBuBEkWwr/kWwBUaFt5RK1zNlww/cjta+YAdVwk4aFKi4
JuHG0uJjTmVxwncK7uVttiMLg5WBvxtpol44I7OkmjguxYlFhcAW1n9nmday77TT
UhZviMoryk302th/y8XQ1y9DFcz3u/CkBThb+4672FtXNFc2Dx127i1PTE2tIZwa
00d+C9kteUxy+fAWMDbGt2dlckkRcO+5Py61awOt/kgWR92PYEZ4Q9cjeFrqSpqw
Fwb4ZuZ6TMXR1V8AkVCdumYf/+jmQ1GpAiU1+NBoHdDVAgMBAAE=
-----END PUBLIC KEY-----
PEM;
    public const MANIFEST = 'update.json';
    public const SIGNATURE = 'update.sig';
    private const SIGN_PREFIX = "accountant-update-v1\n";
    public const MAX_ZIP = 30 * 1024 * 1024;
    private const MAX_TOTAL = 200 * 1024 * 1024;
    private const MAX_FILES = 5000;

    private string $root;
    private string $dir;

    public function __construct(private Config $cfg)
    {
        $this->root = str_replace('\\', '/', (string)realpath(__DIR__ . '/..'));
        $this->dir = $cfg->dataPath() . '/update';
    }

    // ---------- stav ----------

    /** @return array<string, mixed> */
    public function status(): array
    {
        $prev = $this->readJson($this->dir . '/previous/info.json');
        return ['target' => 'php', 'version' => App::VERSION, 'problems' => $this->problems(),
            'previous' => $prev ? ['version' => (string)$prev['version'], 'replaced' => (int)$prev['replaced']] : null, 'failed' => null];
    }

    /** Proč tady aktualizovat nejde (prázdné = jde). @return list<string> */
    private function problems(): array
    {
        $out = [];
        if (trim($this->cfg->update_key) === '') return ['Aktualizace ze správy jsou vypnuté v konfiguraci (update_key).'];
        if (!class_exists(\ZipArchive::class)) $out[] = 'Hosting nemá zapnuté rozšíření PHP „zip“.';
        if (!function_exists('openssl_verify')) $out[] = 'Hosting nemá zapnuté rozšíření PHP „openssl“.';
        if (file_exists(dirname($this->root) . '/.git') || file_exists($this->root . '/.git')) $out[] = 'Server běží přímo z repozitáře, aktualizuj ho přes git.';
        if ($this->cfg->web_dir !== '' && realpath($this->cfg->web_dir) !== realpath($this->root . '/public'))
            $out[] = 'Web je v jiné složce (volba web_dir), balík by ho nezměnil.';
        foreach (['', '/src', '/public', '/public/assets'] as $d) {
            if (is_dir($this->root . $d) && !is_writable($this->root . $d)) $out[] = 'PHP nesmí zapisovat do složky ' . ($d === '' ? 'aplikace' : ltrim($d, '/')) . '.';
        }
        return $out;
    }

    private function requireSupported(): void
    {
        $p = $this->problems();
        if ($p) throw new ApiError(409, 'update_unsupported', implode(' ', $p));
    }

    // ---------- kontrola balíku ----------

    /** Uloží nahraný zip, ověří ho a vrátí, co se nainstaluje. @return array<string, mixed> */
    public function stage(string $zip): array
    {
        $this->requireSupported();
        if ($zip === '') throw new ApiError(400, 'bad_package', 'Soubor je prázdný.');
        if (strlen($zip) > self::MAX_ZIP) throw new ApiError(413, 'too_large', 'Balík je moc velký.');
        $this->mkdir($this->dir);
        $path = $this->dir . '/upload.zip';
        if (file_put_contents($path, $zip) !== strlen($zip)) throw new ApiError(507, 'write_failed', 'Balík se nepodařilo uložit.');
        try {
            [$m] = $this->open($path);
        } catch (ApiError $e) {
            @unlink($path);
            throw $e;
        }
        return ['id' => hash('sha256', $zip), 'version' => $m['version'], 'built' => (int)($m['built'] ?? 0),
            'current' => App::VERSION, 'files' => count($m['files'])];
    }

    /** Ověří podpis i všechny soubory. @return array{0: array<string, mixed>, 1: array<string, string>} */
    private function open(string $path): array
    {
        $zip = new \ZipArchive();
        if ($zip->open($path, \ZipArchive::RDONLY) !== true) throw new ApiError(400, 'bad_package', 'Tohle není platný zip.');
        try {
            $read = function (string $name, int $max) use ($zip): string {
                $st = $zip->statName($name);
                if ($st === false) throw new ApiError(400, 'bad_package', 'V zipu není podepsaný balík pro tenhle server.');
                if ($st['size'] > $max) throw new ApiError(400, 'bad_package', "Soubor $name je moc velký.");
                $data = $zip->getFromName($name);
                if ($data === false) throw new ApiError(400, 'bad_package', "Soubor $name nejde přečíst.");
                return $data;
            };
            $raw = $read(self::MANIFEST, 2 * 1024 * 1024);
            // popis čteme před ověřením jen kvůli srozumitelné hlášce (Python balík má jiný druh podpisu)
            $m = json_decode($raw, true);
            if (is_array($m) && ($m['target'] ?? '') === 'python') throw new ApiError(400, 'wrong_target', 'Tohle je balík pro Python server, tady běží PHP server.');
            $sig = base64_decode(trim($read(self::SIGNATURE, 4096)), true);
            if ($sig === false || openssl_verify(self::SIGN_PREFIX . $raw, $sig, $this->cfg->update_key, OPENSSL_ALGO_SHA256) !== 1)
                throw new ApiError(400, 'bad_signature', 'Podpis balíku nesedí. Balík nevydal správce projektu, nebo ho někdo změnil.');
            if (!is_array($m) || ($m['app'] ?? '') !== 'accountant' || ($m['target'] ?? '') !== 'php' || !is_array($m['files'] ?? null) || !is_string($m['version'] ?? null))
                throw new ApiError(400, 'bad_package', 'Neplatný popis balíku.');
            if (version_compare(PHP_VERSION, (string)($m['php'] ?? '8.1'), '<')) throw new ApiError(400, 'bad_package', "Nová verze potřebuje PHP {$m['php']}, hosting má " . PHP_VERSION . '.');
            if (version_compare($m['version'], App::VERSION, '<')) throw new ApiError(400, 'older_version', "Balík je starší ({$m['version']}) než běžící verze (" . App::VERSION . ').');
            if ($zip->numFiles > self::MAX_FILES || $zip->numFiles !== count($m['files']) + 2) throw new ApiError(400, 'bad_package', 'Obsah zipu neodpovídá popisu balíku.');
            $files = [];
            $total = 0;
            foreach ($m['files'] as $name => $hash) {
                $name = (string)$name;
                $keep = $name === 'data/.htaccess';  // jen pro nahrání přes FTP; na data aktualizace nesahá
                if (!$keep && !self::allowed($name)) throw new ApiError(400, 'bad_package', "Nepovolený soubor v balíku: $name");
                $data = $read($name, self::MAX_ZIP);
                $total += strlen($data);
                if ($total > self::MAX_TOTAL) throw new ApiError(400, 'bad_package', 'Balík je po rozbalení moc velký.');
                if (!is_string($hash) || !hash_equals($hash, hash('sha256', $data))) throw new ApiError(400, 'bad_package', "Soubor $name je poškozený.");
                if (str_ends_with($name, '.php')) self::checkSyntax($name, $data);
                if (!$keep) $files[$name] = $data;
            }
            foreach (['public/index.php', 'public/index.html', 'src/App.php'] as $need)
                if (!isset($files[$need])) throw new ApiError(400, 'bad_package', "V balíku chybí $need.");
            $files[self::MANIFEST] = $raw;
            return [$m, $files];
        } finally {
            $zip->close();
        }
    }

    /** Jen soubory programu a webu; nikdy config.php, data ani cesta ven ze složky. */
    public static function allowed(string $name): bool
    {
        if (preg_match('#^[A-Za-z0-9._-]+(/[A-Za-z0-9._-]+)*$#D', $name) !== 1) return false;
        foreach (explode('/', $name) as $part) if (trim($part, '.') === '') return false;
        return in_array($name, ['.htaccess', 'README.md', 'config.example.php'], true)
            || preg_match('#^(src|public)/#', $name) === 1;
    }

    /** Kód, který tahle verze PHP nepřečte, by server shodil – radši ho odmítnout předem. */
    private static function checkSyntax(string $name, string $code): void
    {
        if (!function_exists('token_get_all')) return;
        try {
            token_get_all($code, TOKEN_PARSE);
        } catch (\ParseError $e) {
            throw new ApiError(400, 'bad_package', "Soubor $name v PHP " . PHP_VERSION . ' nepůjde spustit: ' . $e->getMessage());
        }
    }

    // ---------- instalace a návrat ----------

    /** Nainstaluje dřív zkontrolovaný zip ([$id] z kontroly). @return array<string, mixed> */
    public function install(string $id): array
    {
        $this->requireSupported();
        return $this->locked(function () use ($id) {
            $path = $this->dir . '/upload.zip';
            if (!is_file($path) || !hash_equals((string)hash_file('sha256', $path), $id)) throw new ApiError(409, 'not_staged', 'Nahraj balík znovu.');
            [$m, $files] = $this->open($path);
            // soubory minulé verze, které nová nemá (staré assets/ s jiným hashem)
            $old = $this->readJson($this->root . '/' . self::MANIFEST);
            $gone = array_values(array_filter(array_map('strval', array_keys($old['files'] ?? [])), fn ($f) => !isset($files[$f]) && self::allowed($f)));
            $this->apply($files, $gone);
            @unlink($path);
            return ['ok' => true, 'version' => $m['version']];
        });
    }

    /** Vrátí předchozí verzi; ta současná se uloží místo ní, takže jde vrátit i návrat. @return array<string, mixed> */
    public function rollback(): array
    {
        $this->requireSupported();
        return $this->locked(function () {
            $prev = $this->dir . '/previous';
            $info = $this->readJson("$prev/info.json");
            if (!$info) throw new ApiError(409, 'no_previous', 'Předchozí verze není uložená.');
            $files = [];
            foreach ($info['files'] as $f) {
                $data = $this->okName($f) ? @file_get_contents("$prev/files/$f") : false;
                if ($data === false) throw new ApiError(500, 'backup_damaged', "Záloha předchozí verze je neúplná ($f).");
                $files[$f] = $data;
            }
            $this->apply($files, array_values(array_filter($info['added'], fn ($f) => $this->okName($f))));
            return ['ok' => true, 'version' => (string)$info['version']];
        });
    }

    private function okName(mixed $f): bool { return is_string($f) && ($f === self::MANIFEST || self::allowed($f)); }

    /**
     * Zálohuje dotčené soubory, nové připraví vedle starých a pak je najednou přejmenuje. Když něco selže, vrátí původní.
     * @param array<string, string> $files @param list<string> $gone
     */
    private function apply(array $files, array $gone): void
    {
        @set_time_limit(300);
        ignore_user_abort(true);
        $backup = $this->dir . '/previous.new';
        $this->rmTree($backup);
        $saved = [];
        $added = [];
        foreach ([...array_map('strval', array_keys($files)), ...$gone] as $f) {
            if (!is_file("$this->root/$f")) {
                if (isset($files[$f])) $added[] = $f;
                continue;
            }
            $this->mkdir(dirname("$backup/files/$f"));
            if (!copy("$this->root/$f", "$backup/files/$f")) throw new ApiError(507, 'write_failed', 'Současnou verzi se nepodařilo zálohovat, nic se nezměnilo.');
            $saved[] = $f;
        }
        $info = json_encode(['version' => App::VERSION, 'replaced' => time(), 'files' => $saved, 'added' => $added], JSON_UNESCAPED_SLASHES);
        if (file_put_contents("$backup/info.json", $info) === false) throw new ApiError(507, 'write_failed', 'Současnou verzi se nepodařilo zálohovat, nic se nezměnilo.');

        $tmp = [];
        try {
            foreach ($files as $f => $data) {
                $p = "$this->root/$f";
                if (is_file($p) && hash_equals((string)hash_file('sha256', $p), hash('sha256', $data))) continue;  // beze změny
                $this->mkdir(dirname($p));
                $tmp[$f] = "$p.upd";
                if (@file_put_contents("$p.upd", $data) !== strlen($data)) throw new ApiError(507, 'write_failed', "Nejde zapsat $f, nic se nezměnilo.");
                if (is_file($p)) @chmod("$p.upd", fileperms($p) & 0777);
            }
        } catch (\Throwable $e) {
            foreach ($tmp as $t) @unlink($t);
            throw $e;
        }
        // stránka webu až po souborech, na které odkazuje
        uksort($tmp, fn ($a, $b) => ($a === 'public/index.html') <=> ($b === 'public/index.html'));
        try {
            foreach ($tmp as $f => $t) {
                if (@rename($t, "$this->root/$f")) continue;
                // Windows: právě běžící index.php nejde nahradit přejmenováním, jen přepsat
                if (!@copy($t, "$this->root/$f")) throw new ApiError(500, 'write_failed', "Nejde přepsat $f, zůstala původní verze.");
                @unlink($t);
            }
        } catch (\Throwable $e) {
            foreach ($tmp as $t) @unlink($t);
            foreach ($saved as $f) @copy("$backup/files/$f", "$this->root/$f");
            foreach ($added as $f) @unlink("$this->root/$f");
            $this->freshCode([...$saved, ...$added]);
            throw $e;
        }
        foreach ($gone as $f) @unlink("$this->root/$f");
        $this->freshCode([...array_map('strval', array_keys($files)), ...$gone]);
        $this->rmTree($this->dir . '/previous');
        @rename($backup, $this->dir . '/previous');
    }

    /** Přeložený kód v opcache zahodit, ať hned běží nová verze. @param list<string> $files */
    private function freshCode(array $files): void
    {
        clearstatcache(true);
        if (!function_exists('opcache_invalidate')) return;
        foreach ($files as $f) if (str_ends_with($f, '.php')) @opcache_invalidate("$this->root/$f", true);
    }

    // ---------- soubory ----------

    private function locked(callable $fn): mixed
    {
        $this->mkdir($this->dir);
        $lock = fopen($this->dir . '/lock', 'c');
        if ($lock === false || !flock($lock, LOCK_EX | LOCK_NB)) throw new ApiError(409, 'update_running', 'Jiná aktualizace právě běží.');
        try {
            return $fn();
        } finally {
            flock($lock, LOCK_UN);
            fclose($lock);
        }
    }

    private function mkdir(string $dir): void
    {
        if (!is_dir($dir) && !@mkdir($dir, 0755, true) && !is_dir($dir)) throw new ApiError(507, 'write_failed', 'Nejde vytvořit složku ' . basename($dir) . '.');
    }

    /** @return array<string, mixed>|null */
    private function readJson(string $path): ?array
    {
        $d = is_file($path) ? json_decode((string)file_get_contents($path), true) : null;
        return is_array($d) ? $d : null;
    }

    private function rmTree(string $dir): void
    {
        if (!is_dir($dir)) return;
        foreach (new \RecursiveIteratorIterator(new \RecursiveDirectoryIterator($dir, \FilesystemIterator::SKIP_DOTS), \RecursiveIteratorIterator::CHILD_FIRST) as $f)
            $f->isDir() && !$f->isLink() ? @rmdir($f->getPathname()) : @unlink($f->getPathname());
        @rmdir($dir);
    }
}
