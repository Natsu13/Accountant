<?php
declare(strict_types=1);

namespace Accountant;

/**
 * Konfigurace: výchozí hodnoty ← config.php (pole) ← proměnné prostředí ACCOUNTANT_<NÁZEV>.
 * Stejné volby jako Python server (server/accountant_server/config.py).
 */
final class Config
{
    public string $name = 'Accountant server';
    public string $mode = 'single';           // single = jeden vlastník, multi = víc uživatelů
    public string $registration = 'invite';   // jen multi: open / invite / closed
    public string $data_dir = __DIR__ . '/../data';
    public bool $trust_proxy = false;         // brát X-Forwarded-For/Proto od reverzní proxy
    public int $max_upload_mb = 25;
    public bool $files_enabled = true;        // false = jen data, bez nahrávání souborů
    public int $default_quota_mb = 2048;      // 0 = bez limitu
    public int $min_app_version = 0;
    /** @var string[] */
    public array $web_clients = ['web'];
    public string $web_dir = '';              // složka se sestaveným webem, když ho neservíruje přímo Apache/nginx
    public int $access_ttl_s = 3600;
    public int $refresh_ttl_days = 90;
    public int $tombstone_days = 90;
    public string $update_key = Updater::PUBLIC_KEY; // čí balíky jde nainstalovat ze správy; '' = vypnuto

    public static function load(): self
    {
        $cfg = new self();
        $path = getenv('ACCOUNTANT_CONFIG') ?: __DIR__ . '/../config.php';
        $data = is_file($path) ? (require $path) : [];
        if (!is_array($data)) $data = [];
        foreach (get_object_vars($cfg) as $key => $default) {
            $val = $data[$key] ?? null;
            $env = getenv('ACCOUNTANT_' . strtoupper($key));
            if ($env !== false) {
                $val = match (true) {
                    is_bool($default) => in_array(strtolower($env), ['1', 'true', 'yes'], true),
                    is_int($default) => (int)$env,
                    is_array($default) => array_values(array_filter(array_map('trim', explode(',', $env)))),
                    default => $env,
                };
            }
            if ($val !== null) {
                settype($val, gettype($default));
                $cfg->$key = $val;
            }
        }
        if (!in_array($cfg->mode, ['single', 'multi'], true)) throw new \RuntimeException('mode musí být single nebo multi');
        if (!in_array($cfg->registration, ['open', 'invite', 'closed'], true)) throw new \RuntimeException('registration musí být open, invite nebo closed');
        return $cfg;
    }

    public function dataPath(): string
    {
        if (!is_dir($this->data_dir)) mkdir($this->data_dir, 0700, true);
        return rtrim(str_replace('\\', '/', realpath($this->data_dir) ?: $this->data_dir), '/');
    }

    public function dbPath(): string { return $this->dataPath() . '/accountant.db'; }
    public function blobPath(): string { return $this->dataPath() . '/blobs'; }

    /** Tajemství serveru (falešné soli pro neexistující účty); stejný soubor jako u Python serveru. */
    public function secret(): string
    {
        $p = $this->dataPath() . '/server.secret';
        if (!is_file($p)) {
            file_put_contents($p, random_bytes(32));
            @chmod($p, 0600);
        }
        return (string)file_get_contents($p);
    }
}
