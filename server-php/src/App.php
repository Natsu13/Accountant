<?php
declare(strict_types=1);

namespace Accountant;

use PDO;

/**
 * Accountant server v PHP – stejné API v1 jako Python server (server/accountant_server/app.py),
 * stejná databáze i složka souborů. Server je šifrovaný sklad: data šifruje aplikace a web, server
 * dostane jen šifrované balíčky, hashe a pořadí změn.
 */
final class App
{
    public const VERSION = '1.28';
    public const API_VERSION = 1;
    private const UUID_RE = '/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/';
    private const FILE_ID_RE = '/^[0-9a-f]{64}$/';
    private const COLLECTION_RE = '/^[a-z][a-z0-9_]{0,63}$/';
    private const MAX_RECORD = 1024 * 1024;
    private const MAX_PUSH = 500;
    private const RECOVERY_TTL = 15 * 60;
    private const CNB_URL = 'https://www.cnb.cz/cs/financni-trhy/devizovy-trh/kurzy-devizoveho-trhu/kurzy-devizoveho-trhu/denni_kurz.txt';
    private const CNB_YEAR_URL = 'https://www.cnb.cz/cs/financni-trhy/devizovy-trh/kurzy-devizoveho-trhu/kurzy-devizoveho-trhu/rok.txt?rok=';

    private PDO $db;
    private string $method;
    private string $path;
    /** @var array<string, mixed>|null */
    private ?array $jsonBody = null;

    public function __construct(private Config $cfg)
    {
        $new = !is_file($cfg->dbPath());
        $this->db = new PDO('sqlite:' . $cfg->dbPath(), null, null, [
            PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION,
            PDO::ATTR_DEFAULT_FETCH_MODE => PDO::FETCH_ASSOC,
            PDO::ATTR_TIMEOUT => 30,
        ]);
        $this->db->exec('PRAGMA journal_mode=WAL; PRAGMA foreign_keys=ON; PRAGMA synchronous=NORMAL; PRAGMA busy_timeout=30000');
        $this->db->exec(require __DIR__ . '/schema.php');
        // Server bez admina (starší databáze): admin je první uživatel
        if (!$this->one('SELECT 1 FROM users WHERE is_admin = 1')) {
            $this->exec('UPDATE users SET is_admin = 1 WHERE id = (SELECT MIN(id) FROM users)');
        }
        if ($new || $this->setting('installed') === '') $this->putSetting('installed', (string)time());
        if (!is_dir($cfg->blobPath())) mkdir($cfg->blobPath(), 0700, true);
    }

    // ---------- databáze ----------

    /** @param array<int, mixed> $args */
    private function q(string $sql, array $args = []): \PDOStatement
    {
        $st = $this->db->prepare($sql);
        foreach (array_values($args) as $i => $a) {
            if ($a instanceof Bin) $st->bindValue($i + 1, $a->v, PDO::PARAM_LOB);
            elseif (is_int($a) || is_bool($a)) $st->bindValue($i + 1, (int)$a, PDO::PARAM_INT);
            elseif ($a === null) $st->bindValue($i + 1, null, PDO::PARAM_NULL);
            else $st->bindValue($i + 1, $a);
        }
        $st->execute();
        return $st;
    }

    /** @param array<int, mixed> $args */
    private function exec(string $sql, array $args = []): int { return $this->q($sql, $args)->rowCount(); }

    /** @param array<int, mixed> $args @return array<string, mixed>|null */
    private function row(string $sql, array $args = []): ?array
    {
        $r = $this->q($sql, $args)->fetch();
        return $r === false ? null : $r;
    }

    /** @param array<int, mixed> $args @return list<array<string, mixed>> */
    private function rows(string $sql, array $args = []): array { return $this->q($sql, $args)->fetchAll(); }

    /** @param array<int, mixed> $args */
    private function one(string $sql, array $args = []): mixed
    {
        $v = $this->q($sql, $args)->fetchColumn();
        return $v === false ? null : $v;
    }

    /** Zápisová transakce (BEGIN IMMEDIATE = pořadí seq bez kolizí). */
    private function tx(callable $fn): mixed
    {
        $this->db->exec('BEGIN IMMEDIATE');
        try {
            $r = $fn();
            $this->db->exec('COMMIT');
            return $r;
        } catch (\Throwable $e) {
            $this->db->exec('ROLLBACK');
            throw $e;
        }
    }

    private function setting(string $key, string $default = ''): string
    {
        $v = $this->one('SELECT value FROM server_settings WHERE key = ?', [$key]);
        return $v === null ? $default : (string)$v;
    }

    private function putSetting(string $key, string $value): void
    {
        $this->exec('INSERT INTO server_settings (key, value) VALUES (?,?) ON CONFLICT(key) DO UPDATE SET value = excluded.value', [$key, $value]);
    }

    // ---------- požadavek a odpověď ----------

    public function handle(string $method, string $path): void
    {
        $this->method = $method;
        $this->path = $path;
        try {
            $this->janitor();
            $out = $this->route();
            if ($out !== null) $this->json($out);
        } catch (ApiError $e) {
            $this->json(['error' => $e->errorCode, 'message' => $e->getMessage()], $e->status);
        } catch (\Throwable $e) {
            error_log('Accountant: ' . $e);
            $this->json(['error' => 'server_error', 'message' => 'chyba serveru'], 500);
        }
    }

    /** @param array<string, mixed>|list<mixed> $data */
    private function json(array $data, int $status = 200): void
    {
        http_response_code($status);
        header('Content-Type: application/json');
        header('Cache-Control: no-store');
        echo json_encode($data, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES | JSON_PRESERVE_ZERO_FRACTION);
    }

    /** @return array<string, mixed> */
    private function body(): array
    {
        if ($this->jsonBody === null) {
            $raw = file_get_contents('php://input');
            $data = $raw === '' || $raw === false ? [] : json_decode($raw, true);
            if (!is_array($data)) throw new ApiError(422, 'bad_request', 'tělo musí být JSON objekt');
            $this->jsonBody = $data;
        }
        return $this->jsonBody;
    }

    private function str(string $key, bool $required = true, int $max = 100000, int $min = 0): ?string
    {
        $v = $this->body()[$key] ?? null;
        if ($v === null) {
            if ($required) throw new ApiError(422, 'bad_request', "chybí $key");
            return null;
        }
        if (!is_string($v) || strlen($v) > $max || mb_strlen($v) < $min) throw new ApiError(422, 'bad_request', "neplatné $key");
        return $v;
    }

    private function b64(?string $text, ?int $length = null, string $what = 'value'): string
    {
        $raw = Util::b64d($text ?? '');
        if ($raw === null) throw new ApiError(400, 'bad_request', "$what: neplatné base64url");
        if ($length !== null && strlen($raw) !== $length) throw new ApiError(400, 'bad_request', "$what: čekám $length B");
        return $raw;
    }

    private function wrapBytes(?string $text, string $what): string
    {
        $raw = $this->b64($text, null, $what);
        if (!Util::looksEncrypted($raw, Util::KIND_WRAP)) throw new ApiError(400, 'not_encrypted', "$what není šifrovaný obal klíče");
        return $raw;
    }

    /** @param mixed $k @return array<string, mixed> */
    private function kdf(mixed $k): array
    {
        if (!is_array($k) || !is_string($k['salt'] ?? null) || !is_int($k['ops'] ?? null) || !is_int($k['mem'] ?? null))
            throw new ApiError(422, 'bad_request', 'neplatné kdf');
        $alg = $k['alg'] ?? 'argon2id13';
        if ($k['ops'] < 2 || $k['ops'] > 20 || $k['mem'] < 16 * 1024 * 1024 || $k['mem'] > 1024 * 1024 * 1024)
            throw new ApiError(422, 'bad_request', 'kdf mimo rozsah');
        if ($alg !== 'argon2id13') throw new ApiError(400, 'bad_request', 'nepodporovaný kdf');
        $this->b64($k['salt'], 16, 'kdf.salt');
        return ['alg' => $alg, 'ops' => $k['ops'], 'mem' => $k['mem'], 'salt' => $k['salt']];
    }

    private function device(): string
    {
        return $this->str('device', false, 100) ?? '?';
    }

    private function clientIp(): string
    {
        if ($this->cfg->trust_proxy && !empty($_SERVER['HTTP_X_FORWARDED_FOR'])) return trim(explode(',', $_SERVER['HTTP_X_FORWARDED_FOR'])[0]);
        return $_SERVER['REMOTE_ADDR'] ?? '?';
    }

    private function isHttps(): bool
    {
        if (!empty($_SERVER['HTTPS']) && $_SERVER['HTTPS'] !== 'off') return true;
        return $this->cfg->trust_proxy && ($_SERVER['HTTP_X_FORWARDED_PROTO'] ?? '') === 'https';
    }

    private function queryInt(string $key, int $default, int $min, int $max): int
    {
        $v = $_GET[$key] ?? null;
        if ($v === null) return $default;
        if (!is_string($v) || preg_match('/^-?\d+$/', $v) !== 1 || (int)$v < $min || (int)$v > $max)
            throw new ApiError(422, 'bad_request', "neplatné $key");
        return (int)$v;
    }

    /** Omezení počtu pokusů (klouzavé okno v databázi). */
    private function allow(string $key, int $limit, int $window): bool
    {
        $t = microtime(true);
        $this->exec('DELETE FROM rate_hits WHERE key = ? AND ts <= ?', [$key, $t - $window]);
        if ((int)$this->one('SELECT COUNT(*) FROM rate_hits WHERE key = ?', [$key]) >= $limit) return false;
        $this->exec('INSERT INTO rate_hits (key, ts) VALUES (?, ?)', [$key, $t]);
        return true;
    }

    private function log(?int $userId, bool $ok, string $kind): void
    {
        $this->exec('INSERT INTO login_log (user_id, ts, ip, ok, kind) VALUES (?,?,?,?,?)', [$userId, time(), $this->clientIp(), $ok, $kind]);
    }

    /** Jednou denně: staré tombstony, prošlé relace, starý log a pokusy (jako `accountant-server purge`). */
    private function janitor(): void
    {
        if ((int)$this->setting('lastPurge', '0') > time() - 86400) return;
        $this->putSetting('lastPurge', (string)time());
        $limit = time() - $this->cfg->tombstone_days * 86400;
        $this->tx(function () use ($limit) {
            foreach ($this->rows('SELECT vault_id, MAX(seq) AS mx FROM records WHERE deleted = 1 AND updated < ? GROUP BY vault_id', [$limit]) as $r) {
                $this->exec('DELETE FROM records WHERE vault_id = ? AND deleted = 1 AND updated < ?', [$r['vault_id'], $limit]);
                $this->exec('UPDATE vaults SET purged_seq = MAX(purged_seq, ?) WHERE id = ?', [$r['mx'], $r['vault_id']]);
            }
            $this->exec('DELETE FROM sessions WHERE refresh_exp < ?', [time()]);
            $this->exec('DELETE FROM login_log WHERE ts < ?', [time() - 365 * 86400]);
            $this->exec('DELETE FROM rate_hits WHERE ts < ?', [microtime(true) - 3600]);
        });
    }

    // ---------- směrování ----------

    /** @return array<string, mixed>|null */
    private function route(): ?array
    {
        $m = $this->method;
        $p = $this->path;
        $v = '([0-9a-f-]{36})';
        $routes = [
            ['GET', '#^/\.well-known/accountant$#', 'wellKnown'],
            ['GET', '#^/v1/health$#', 'health'],
            ['GET', '#^/v1/rates/cnb$#', 'ratesDaily'],
            ['GET', '#^/v1/rates/cnb/(-?\d+)$#', 'ratesYear'],
            ['GET', '#^/v1/vies/([^/]+)/([^/]+)$#', 'vies'],
            ['POST', '#^/v1/auth/prelogin$#', 'prelogin'],
            ['POST', '#^/v1/auth/register$#', 'register'],
            ['POST', '#^/v1/auth/login$#', 'login'],
            ['POST', '#^/v1/auth/refresh$#', 'refresh'],
            ['POST', '#^/v1/auth/logout$#', 'logout'],
            ['POST', '#^/v1/auth/recover$#', 'recover'],
            ['GET', '#^/v1/account$#', 'account'],
            ['PUT', '#^/v1/account/password$#', 'changePassword'],
            ['PUT', '#^/v1/account/recovery$#', 'changeRecovery'],
            ['GET', '#^/v1/account/sessions$#', 'sessions'],
            ['DELETE', '#^/v1/account/sessions/(\d+)$#', 'revokeSession'],
            ['GET', '#^/v1/account/logins$#', 'logins'],
            ['POST', '#^/v1/account/totp/setup$#', 'totpSetup'],
            ['POST', '#^/v1/account/totp/enable$#', 'totpEnable'],
            ['POST', '#^/v1/account/totp/disable$#', 'totpDisable'],
            ['POST', '#^/v1/account/delete$#', 'deleteAccount'],
            ['POST', "#^/v1/vaults/$v/push$#", 'push'],
            ['GET', "#^/v1/vaults/$v/changes$#", 'changes'],
            ['GET', "#^/v1/vaults/$v/blobs$#", 'listBlobs'],
            ['PUT', "#^/v1/vaults/$v/blobs/([^/]+)$#", 'putBlob'],
            ['GET', "#^/v1/vaults/$v/blobs/([^/]+)$#", 'getBlob'],
            ['HEAD', "#^/v1/vaults/$v/blobs/([^/]+)$#", 'headBlob'],
            ['DELETE', "#^/v1/vaults/$v/blobs/([^/]+)$#", 'deleteBlob'],
            ['PUT', "#^/v1/vaults/$v/public/([A-Za-z0-9_-]{16,64})$#", 'putPublic'],
            ['DELETE', "#^/v1/vaults/$v/public/([A-Za-z0-9_-]{16,64})$#", 'deletePublic'],
            ['GET', '#^/v1/public/([A-Za-z0-9_-]{16,64})$#', 'getPublic'],
            ['GET', '#^/v1/admin/overview$#', 'adminOverview'],
            ['GET', '#^/v1/admin/users$#', 'adminUsers'],
            ['PUT', '#^/v1/admin/users/(\d+)$#', 'adminUserChange'],
            ['DELETE', '#^/v1/admin/users/(\d+)/sessions$#', 'adminLogoutUser'],
            ['DELETE', '#^/v1/admin/users/(\d+)$#', 'adminDeleteUser'],
            ['PUT', '#^/v1/admin/settings$#', 'adminSettings'],
            ['GET', '#^/v1/tax-years$#', 'taxYears'],
            ['GET', '#^/v1/admin/tax-years$#', 'adminTaxYears'],
            ['PUT', '#^/v1/admin/tax-years/(\d{4})$#', 'adminTaxYearPut'],
            ['DELETE', '#^/v1/admin/tax-years/(\d{4})$#', 'adminTaxYearDelete'],
            ['GET', '#^/v1/admin/update$#', 'updateStatus'],
            ['POST', '#^/v1/admin/update/check$#', 'updateCheck'],
            ['POST', '#^/v1/admin/update/install$#', 'updateInstall'],
            ['POST', '#^/v1/admin/update/rollback$#', 'updateRollback'],
            ['POST', '#^/v1/admin/deploy-token$#', 'deployTokenCreate'],
            ['DELETE', '#^/v1/admin/deploy-token$#', 'deployTokenDelete'],
            ['GET', '#^/v1/deploy$#', 'deployStatus'],
            ['POST', '#^/v1/deploy$#', 'deploy'],
            ['GET', '#^/v1/admin/invites$#', 'adminInvites'],
            ['POST', '#^/v1/admin/invites$#', 'adminInviteCreate'],
            ['DELETE', '#^/v1/admin/invites/(\d+)$#', 'adminInviteDelete'],
            ['GET', '#^/v1/admin/logins$#', 'adminLogins'],
        ];
        $pathMatched = false;
        foreach ($routes as [$rm, $re, $fn]) {
            if (preg_match($re, $p, $mm) !== 1) continue;
            $pathMatched = true;
            if ($rm !== $m) continue;
            return $this->$fn(...array_slice($mm, 1));
        }
        if ($pathMatched) throw new ApiError(405, 'method_not_allowed');
        if (str_starts_with($p, '/v1/') || str_starts_with($p, '/.well-known/')) throw new ApiError(404, 'not_found');
        $this->serveWeb($p);
        return null;
    }

    // ---------- přihlášený uživatel ----------

    /** Token z hlavičky Authorization, '' = chybí. */
    private function bearer(): string
    {
        $h = $_SERVER['HTTP_AUTHORIZATION'] ?? $_SERVER['REDIRECT_HTTP_AUTHORIZATION'] ?? '';
        if ($h === '' && function_exists('getallheaders')) {
            foreach (getallheaders() as $k => $val) if (strtolower((string)$k) === 'authorization') $h = (string)$val;
        }
        return stripos($h, 'bearer ') === 0 ? trim(substr($h, 7)) : '';
    }

    /** @return array<string, mixed> */
    private function auth(array $scopes = ['full']): array
    {
        $token = $this->bearer();
        if ($token === '') throw new ApiError(401, 'unauthorized');
        $row = $this->row('SELECT s.id AS session_id, s.scope, u.* FROM sessions s JOIN users u ON u.id = s.user_id '
            . 'WHERE s.access_hash = ? AND s.access_exp > ?', [new Bin(Util::tokenHash($token)), time()]);
        if ($row === null) throw new ApiError(401, 'unauthorized');
        if ($row['blocked']) throw new ApiError(403, 'blocked');
        if (!in_array($row['scope'], $scopes, true)) throw new ApiError(403, 'forbidden', 'relace pro obnovu smí jen změnit heslo');
        $this->exec('UPDATE sessions SET last_seen = ? WHERE id = ?', [time(), $row['session_id']]);
        return $row;
    }

    /** @return array<string, mixed> */
    private function admin(): array
    {
        $u = $this->auth();
        if (!$u['is_admin']) throw new ApiError(403, 'forbidden', 'jen pro správce serveru');
        return $u;
    }

    /** @return array<string, mixed> */
    private function member(string $vaultId): array
    {
        $u = $this->auth();
        $row = $this->row('SELECT v.*, m.role FROM vaults v JOIN members m ON m.vault_id = v.id WHERE v.id = ? AND m.user_id = ?', [$vaultId, $u['id']]);
        if ($row === null) throw new ApiError(404, 'vault_not_found');
        return $row;
    }

    /** @param array<string, mixed> $user */
    private function quotaBytes(array $user): int
    {
        $mb = $user['quota_mb'] ?? null;
        $mb = $mb === null ? $this->cfg->default_quota_mb : (int)$mb;
        return $mb ? $mb * 1024 * 1024 : 0;
    }

    private function vaultQuota(string $vaultId): int
    {
        $owner = $this->row("SELECT u.* FROM members m JOIN users u ON u.id = m.user_id WHERE m.vault_id = ? AND m.role = 'owner'", [$vaultId]);
        return $owner ? $this->quotaBytes($owner) : 0;
    }

    /** @return array<string, mixed> */
    private function issue(int $userId, string $device, string $scope = 'full'): array
    {
        $access = Util::newToken();
        $refresh = Util::newToken();
        $t = time();
        $ttl = $scope === 'full' ? $this->cfg->access_ttl_s : self::RECOVERY_TTL;
        $refreshExp = $scope === 'full' ? $t + $this->cfg->refresh_ttl_days * 86400 : $t + self::RECOVERY_TTL;
        $this->exec('INSERT INTO sessions (user_id, device, access_hash, access_exp, refresh_hash, refresh_exp, scope, created, last_seen, ip) '
            . 'VALUES (?,?,?,?,?,?,?,?,?,?)', [$userId, $device, new Bin(Util::tokenHash($access)), $t + $ttl,
            new Bin(Util::tokenHash($refresh)), $refreshExp, $scope, $t, $t, $this->clientIp()]);
        $out = ['accessToken' => $access, 'expiresIn' => $ttl, 'sessionId' => (int)$this->db->lastInsertId(), 'scope' => $scope];
        if ($scope === 'full') $out['refreshToken'] = $refresh;
        return $out;
    }

    /** @return list<array<string, mixed>> */
    private function vaultsOf(int $userId): array
    {
        return array_map(fn ($r) => [
            'id' => $r['vault_id'], 'role' => $r['role'], 'wrapPassword' => Util::b64e($r['wrap_password']),
            'wrapRecovery' => $r['wrap_recovery'] !== null ? Util::b64e($r['wrap_recovery']) : null,
            'seq' => $r['seq'], 'usedBytes' => $r['used_bytes'],
        ], $this->rows('SELECT m.vault_id, m.role, m.wrap_password, m.wrap_recovery, v.seq, v.used_bytes FROM members m '
            . 'JOIN vaults v ON v.id = m.vault_id WHERE m.user_id = ?', [$userId]));
    }

    private function registrationState(): string
    {
        if ($this->cfg->mode === 'single') return $this->one('SELECT 1 FROM users LIMIT 1') ? 'closed' : 'open';
        return $this->setting('registration', $this->cfg->registration);
    }

    private function filesEnabled(): bool
    {
        return $this->setting('files', $this->cfg->files_enabled ? '1' : '0') === '1';
    }

    // ---------- informace o serveru ----------

    private function wellKnown(): array
    {
        $msg = $this->setting('message');
        return ['app' => 'accountant', 'api' => self::API_VERSION, 'version' => self::VERSION, 'impl' => 'php',
            'name' => $this->cfg->name, 'mode' => $this->cfg->mode, 'registration' => $this->registrationState(),
            'tls' => $this->isHttps(), 'formats' => [1], 'minAppVersion' => $this->cfg->min_app_version,
            'maxUploadMb' => $this->cfg->max_upload_mb, 'defaultQuotaMb' => $this->cfg->default_quota_mb,
            'webClients' => $this->cfg->web_clients, 'message' => $msg !== '' ? $msg : null,
            'messageLevel' => $this->setting('messageLevel', 'info'), 'files' => $this->filesEnabled()];
    }

    private function health(): array
    {
        $this->one('SELECT 1');
        return ['ok' => true];
    }

    /** Kurzovní lístek ČNB pro web (prohlížeč ho kvůli CORS nestáhne sám); cache v souboru. */
    private function cnb(string $url, string $file, int $maxAge, callable $valid): never
    {
        $cache = $this->cfg->dataPath() . '/cache';
        if (!is_dir($cache)) mkdir($cache, 0700, true);
        $path = "$cache/$file";
        $body = is_file($path) ? (string)file_get_contents($path) : '';
        if ($body === '' || ($maxAge > 0 && time() - filemtime($path) > $maxAge)) {
            $fresh = @file_get_contents($url, false, stream_context_create(['http' => ['timeout' => 15], 'https' => ['timeout' => 15]]));
            if (is_string($fresh) && $valid($fresh)) {
                file_put_contents("$path.tmp", $fresh);
                rename("$path.tmp", $path);
                $body = $fresh;
            } elseif ($body === '') {
                throw new ApiError(502, 'rates_unavailable', 'ČNB není dostupná');
            }
        }
        header('Content-Type: text/plain; charset=utf-8');
        echo $body;
        exit;
    }

    private function ratesDaily(): never
    {
        $this->auth();
        $this->cnb(self::CNB_URL, 'cnb.txt', 30 * 60, fn ($b) => str_contains($b, '|'));
    }

    private function ratesYear(string $year): never
    {
        $this->auth();
        $y = (int)$year;
        $now = (int)date('Y');
        if ($y < 1991 || $y > $now) throw new ApiError(400, 'bad_request', 'neplatný rok');
        $this->cnb(self::CNB_YEAR_URL . $y, "cnb-$y.txt", $y === $now ? 6 * 3600 : 0, fn ($b) => str_starts_with($b, 'Datum|'));
    }

    /** Ověření DIČ ve VIES pro web (služba EU nepovoluje CORS); odpověď VIES beze změny. */
    private function vies(string $cc, string $number): never
    {
        $this->auth();
        if (!preg_match('/^[A-Z]{2}$/', $cc) || !preg_match('/^[0-9A-Z+*]{2,14}$/', $number)) throw new ApiError(400, 'bad_request', 'neplatné DIČ');
        $url = "https://ec.europa.eu/taxation_customs/vies/rest-api/ms/$cc/vat/" . rawurlencode($number);
        $ctx = stream_context_create(['http' => ['timeout' => 15, 'header' => "Accept: application/json\r\n"]]);
        $body = @file_get_contents($url, false, $ctx);
        if (!is_string($body) || $body === '') throw new ApiError(502, 'vies_unavailable', 'VIES není dostupný');
        header('Content-Type: application/json');
        echo $body;
        exit;
    }

    // ---------- účet ----------

    private function prelogin(): array
    {
        if (!$this->allow('prelogin:' . $this->clientIp(), 60, 60)) throw new ApiError(429, 'rate_limited');
        $email = trim((string)$this->str('email'));
        $kdf = $this->one('SELECT kdf FROM users WHERE email = ?', [$email]);
        if ($kdf !== null) return ['kdf' => json_decode((string)$kdf, true)];
        // neexistující účet: stálá falešná sůl, aby nešlo zjistit, kdo má účet
        $fake = substr(hash_hmac('sha256', mb_strtolower($email), $this->cfg->secret(), true), 0, 16);
        return ['kdf' => ['alg' => 'argon2id13', 'ops' => Util::OPS_DEFAULT, 'mem' => Util::MEM_DEFAULT, 'salt' => Util::b64e($fake)]];
    }

    private function register(): array
    {
        if (!$this->allow('login:' . $this->clientIp(), 30, 60)) throw new ApiError(429, 'rate_limited');
        if ($this->registrationState() === 'closed') throw new ApiError(403, 'registration_closed');
        $email = trim((string)$this->str('email', true, 254, 3));
        if (!str_contains($email, '@')) throw new ApiError(400, 'bad_request', 'neplatný e-mail');
        $vaultId = (string)$this->str('vaultId');
        if (preg_match(self::UUID_RE, $vaultId) !== 1) throw new ApiError(400, 'bad_request', 'vaultId musí být UUID (malá písmena)');
        $kdf = $this->kdf($this->body()['kdf'] ?? null);
        $authKey = $this->b64($this->str('authKey'), 32, 'authKey');
        $wrapP = $this->wrapBytes($this->str('wrapPassword'), 'wrapPassword');
        $wr = $this->str('wrapRecovery', false);
        $ra = $this->str('recoveryAuth', false);
        $wrapR = $wr ? $this->wrapBytes($wr, 'wrapRecovery') : null;
        $recHash = $ra ? Util::sha256($this->b64($ra, 32, 'recoveryAuth')) : null;
        if (($wrapR === null) !== ($recHash === null)) throw new ApiError(400, 'bad_request', 'wrapRecovery a recoveryAuth patří k sobě');
        $device = $this->device();
        $invite = trim((string)($this->str('invite', false) ?? ''));
        $uid = $this->tx(function () use ($email, $vaultId, $kdf, $authKey, $wrapP, $wrapR, $recHash, $invite) {
            $inviteHash = null;
            if ($this->cfg->mode === 'multi' && $this->registrationState() === 'invite') {
                $inviteHash = Util::tokenHash($invite);
                if (!$this->row('SELECT 1 FROM invites WHERE code_hash = ? AND used_by IS NULL AND expires > ?', [new Bin($inviteHash), time()]))
                    throw new ApiError(403, 'invite_required');
            }
            if ($this->cfg->mode === 'single' && $this->one('SELECT 1 FROM users')) throw new ApiError(403, 'registration_closed');
            if ($this->one('SELECT 1 FROM users WHERE email = ?', [$email])) throw new ApiError(409, 'email_taken');
            if ($this->one('SELECT 1 FROM vaults WHERE id = ?', [$vaultId])) throw new ApiError(409, 'vault_exists');
            $first = $this->one('SELECT 1 FROM users') === null;
            $this->exec('INSERT INTO users (email, auth_hash, kdf, recovery_hash, is_admin, created) VALUES (?,?,?,?,?,?)',
                [$email, new Bin(Util::sha256($authKey)), json_encode($kdf), $recHash === null ? null : new Bin($recHash), $first, time()]);
            $uid = (int)$this->db->lastInsertId();
            $this->exec('INSERT INTO vaults (id, created) VALUES (?,?)', [$vaultId, time()]);
            $this->exec('INSERT INTO members (vault_id, user_id, role, wrap_password, wrap_recovery) VALUES (?,?,?,?,?)',
                [$vaultId, $uid, 'owner', new Bin($wrapP), $wrapR === null ? null : new Bin($wrapR)]);
            if ($inviteHash !== null) $this->exec('UPDATE invites SET used_by = ? WHERE code_hash = ?', [$uid, new Bin($inviteHash)]);
            return $uid;
        });
        $this->log($uid, true, 'register');
        return [...$this->issue($uid, $device), 'vaults' => $this->vaultsOf($uid)];
    }

    private function login(): array
    {
        $email = trim((string)$this->str('email'));
        if (!$this->allow('login:' . $this->clientIp(), 30, 60) || !$this->allow('email:' . mb_strtolower($email), 10, 60))
            throw new ApiError(429, 'rate_limited');
        $user = $this->row('SELECT * FROM users WHERE email = ?', [$email]);
        $authKey = $this->b64($this->str('authKey'), 32, 'authKey');
        if ($user === null || !hash_equals((string)$user['auth_hash'], Util::sha256($authKey))) {
            $this->log($user ? (int)$user['id'] : null, false, 'login');
            throw new ApiError(401, 'bad_credentials');
        }
        if ($user['blocked']) throw new ApiError(403, 'blocked');
        if ($user['totp_enabled']) {
            $code = $this->str('totp', false);
            if (!$code) throw new ApiError(401, 'totp_required');
            if (!Util::totpVerify((string)$user['totp_secret'], $code)) {
                $this->log((int)$user['id'], false, 'totp');
                throw new ApiError(401, 'bad_totp');
            }
        }
        $this->log((int)$user['id'], true, 'login');
        return [...$this->issue((int)$user['id'], $this->device()), 'vaults' => $this->vaultsOf((int)$user['id'])];
    }

    private function refresh(): array
    {
        $token = (string)$this->str('refreshToken');
        return $this->tx(function () use ($token) {
            $s = $this->row("SELECT s.*, u.blocked FROM sessions s JOIN users u ON u.id = s.user_id "
                . "WHERE s.refresh_hash = ? AND s.refresh_exp > ? AND s.scope = 'full'", [new Bin(Util::tokenHash($token)), time()]);
            if ($s === null || $s['blocked']) throw new ApiError(401, 'unauthorized');
            $access = Util::newToken();
            $refresh = Util::newToken();
            $t = time();
            $this->exec('UPDATE sessions SET access_hash = ?, access_exp = ?, refresh_hash = ?, refresh_exp = ?, last_seen = ?, ip = ? WHERE id = ?',
                [new Bin(Util::tokenHash($access)), $t + $this->cfg->access_ttl_s, new Bin(Util::tokenHash($refresh)),
                    $t + $this->cfg->refresh_ttl_days * 86400, $t, $this->clientIp(), $s['id']]);
            return ['accessToken' => $access, 'refreshToken' => $refresh, 'expiresIn' => $this->cfg->access_ttl_s,
                'sessionId' => $s['id'], 'scope' => 'full'];
        });
    }

    private function logout(): array
    {
        $u = $this->auth(['full', 'recovery']);
        $this->exec('DELETE FROM sessions WHERE id = ?', [$u['session_id']]);
        return ['ok' => true];
    }

    private function recover(): array
    {
        $email = trim((string)$this->str('email'));
        if (!$this->allow('login:' . $this->clientIp(), 30, 60) || !$this->allow('email:' . mb_strtolower($email), 10, 60))
            throw new ApiError(429, 'rate_limited');
        $user = $this->row('SELECT * FROM users WHERE email = ?', [$email]);
        $proof = Util::sha256($this->b64($this->str('recoveryAuth'), 32, 'recoveryAuth'));
        if ($user === null || !$user['recovery_hash'] || !hash_equals((string)$user['recovery_hash'], $proof)) {
            $this->log($user ? (int)$user['id'] : null, false, 'recover');
            throw new ApiError(401, 'bad_credentials');
        }
        if ($user['blocked']) throw new ApiError(403, 'blocked');
        $this->log((int)$user['id'], true, 'recover');
        return [...$this->issue((int)$user['id'], $this->device(), 'recovery'), 'vaults' => $this->vaultsOf((int)$user['id'])];
    }

    private function account(): array
    {
        $u = $this->auth();
        return ['email' => $u['email'], 'isAdmin' => (bool)$u['is_admin'], 'totp' => (bool)$u['totp_enabled'],
            'kdf' => json_decode((string)$u['kdf'], true), 'quotaBytes' => $this->quotaBytes($u),
            'vaults' => $this->vaultsOf((int)$u['id']), 'sessionId' => $u['session_id']];
    }

    /** @param mixed $list @return array<string, string> vaultId → obal */
    private function wraps(mixed $list, int $userId): array
    {
        if (!is_array($list)) throw new ApiError(422, 'bad_request', 'chybí wraps');
        $wraps = [];
        foreach ($list as $w) {
            if (!is_array($w) || !is_string($w['vaultId'] ?? null) || !is_string($w['wrap'] ?? null)) throw new ApiError(422, 'bad_request', 'neplatné wraps');
            $wraps[$w['vaultId']] = $this->wrapBytes($w['wrap'], 'wrap');
        }
        $mine = array_column($this->vaultsOf($userId), 'id');
        $keys = array_keys($wraps);
        sort($mine);
        sort($keys);
        if ($mine !== $keys) throw new ApiError(400, 'bad_request', 'chybí nebo přebývá obal klíče některého trezoru');
        return $wraps;
    }

    private function changePassword(): array
    {
        $u = $this->auth(['full', 'recovery']);
        if ($u['scope'] === 'full') {
            $cur = $this->b64($this->str('currentAuthKey', false), 32, 'currentAuthKey');
            if (!hash_equals((string)$u['auth_hash'], Util::sha256($cur))) throw new ApiError(401, 'bad_credentials');
        }
        $kdf = $this->kdf($this->body()['kdf'] ?? null);
        $newHash = Util::sha256($this->b64($this->str('authKey'), 32, 'authKey'));
        $wraps = $this->wraps($this->body()['wraps'] ?? null, (int)$u['id']);
        $this->tx(function () use ($u, $kdf, $newHash, $wraps) {
            $this->exec('UPDATE users SET auth_hash = ?, kdf = ? WHERE id = ?', [new Bin($newHash), json_encode($kdf), $u['id']]);
            foreach ($wraps as $vid => $w) $this->exec('UPDATE members SET wrap_password = ? WHERE vault_id = ? AND user_id = ?', [new Bin($w), $vid, $u['id']]);
            // ostatní relace (i ukradené) končí; aktuální zůstává
            $this->exec('DELETE FROM sessions WHERE user_id = ? AND id != ?', [$u['id'], $u['session_id']]);
            if ($u['scope'] === 'recovery') $this->exec('DELETE FROM sessions WHERE id = ?', [$u['session_id']]);
        });
        return ['ok' => true, 'relogin' => $u['scope'] === 'recovery'];
    }

    private function changeRecovery(): array
    {
        $u = $this->auth();
        $hash = Util::sha256($this->b64($this->str('recoveryAuth'), 32, 'recoveryAuth'));
        $wraps = $this->wraps($this->body()['wraps'] ?? null, (int)$u['id']);
        $this->tx(function () use ($u, $hash, $wraps) {
            $this->exec('UPDATE users SET recovery_hash = ? WHERE id = ?', [new Bin($hash), $u['id']]);
            foreach ($wraps as $vid => $w) $this->exec('UPDATE members SET wrap_recovery = ? WHERE vault_id = ? AND user_id = ?', [new Bin($w), $vid, $u['id']]);
        });
        return ['ok' => true];
    }

    private function sessions(): array
    {
        $u = $this->auth();
        $rows = $this->rows('SELECT id, device, created, last_seen, ip, scope FROM sessions WHERE user_id = ? AND refresh_exp > ? ORDER BY last_seen DESC', [$u['id'], time()]);
        return ['sessions' => array_map(fn ($r) => [...$r, 'current' => $r['id'] === $u['session_id']], $rows)];
    }

    private function revokeSession(string $id): array
    {
        $u = $this->auth();
        $this->exec('DELETE FROM sessions WHERE id = ? AND user_id = ?', [(int)$id, $u['id']]);
        return ['ok' => true];
    }

    private function logins(): array
    {
        $u = $this->auth();
        return ['logins' => $this->rows('SELECT ts, ip, ok, kind FROM login_log WHERE user_id = ? ORDER BY ts DESC LIMIT 50', [$u['id']])];
    }

    private function totpSetup(): array
    {
        $u = $this->auth();
        if ($u['totp_enabled']) throw new ApiError(409, 'totp_enabled');
        $s = Util::totpSecret();
        $this->exec('UPDATE users SET totp_secret = ? WHERE id = ?', [$s, $u['id']]);
        return ['secret' => $s, 'uri' => Util::totpUri($s, (string)$u['email'], $this->cfg->name)];
    }

    private function totpEnable(): array
    {
        $u = $this->auth();
        if (!$u['totp_secret'] || !Util::totpVerify((string)$u['totp_secret'], $this->str('code'))) throw new ApiError(400, 'bad_totp');
        $this->exec('UPDATE users SET totp_enabled = 1 WHERE id = ?', [$u['id']]);
        return ['ok' => true];
    }

    private function totpDisable(): array
    {
        $u = $this->auth();
        if ($u['totp_enabled'] && !Util::totpVerify((string)$u['totp_secret'], $this->str('code'))) throw new ApiError(400, 'bad_totp');
        $this->exec('UPDATE users SET totp_enabled = 0, totp_secret = NULL WHERE id = ?', [$u['id']]);
        return ['ok' => true];
    }

    private function deleteAccount(): array
    {
        $u = $this->auth();
        if (!hash_equals((string)$u['auth_hash'], Util::sha256($this->b64($this->str('authKey'), 32, 'authKey')))) throw new ApiError(401, 'bad_credentials');
        $this->deleteUser((int)$u['id']);
        return ['ok' => true];
    }

    /** Smaže uživatele, jeho relace a trezory, jejichž je vlastníkem (včetně souborů). */
    private function deleteUser(int $userId): void
    {
        $owned = array_column($this->rows("SELECT vault_id FROM members WHERE user_id = ? AND role = 'owner'", [$userId]), 'vault_id');
        $this->tx(function () use ($owned, $userId) {
            foreach ($owned as $vid) $this->exec('DELETE FROM vaults WHERE id = ?', [$vid]);
            $this->exec('DELETE FROM users WHERE id = ?', [$userId]);
            $this->exec('DELETE FROM login_log WHERE user_id = ?', [$userId]);
        });
        foreach ($owned as $vid) self::rmTree($this->cfg->blobPath() . '/' . $vid);
    }

    private static function rmTree(string $dir): void
    {
        if (!is_dir($dir)) return;
        $it = new \RecursiveIteratorIterator(new \RecursiveDirectoryIterator($dir, \FilesystemIterator::SKIP_DOTS), \RecursiveIteratorIterator::CHILD_FIRST);
        foreach ($it as $f) $f->isDir() ? @rmdir($f->getPathname()) : @unlink($f->getPathname());
        @rmdir($dir);
    }

    // ---------- synchronizace záznamů ----------

    private function push(string $vaultId): array
    {
        $this->member($vaultId);
        $records = $this->body()['records'] ?? null;
        if (!is_array($records)) throw new ApiError(422, 'bad_request', 'chybí records');
        if (count($records) > self::MAX_PUSH) throw new ApiError(413, 'too_many', 'nejvýš ' . self::MAX_PUSH . ' záznamů najednou');
        $prepared = [];
        foreach ($records as $r) {
            if (!is_array($r) || !is_string($r['collection'] ?? null) || !is_string($r['uid'] ?? null)) throw new ApiError(422, 'bad_request', 'neplatný záznam');
            $coll = $r['collection'];
            $uid = $r['uid'];
            if (preg_match(self::COLLECTION_RE, $coll) !== 1 || preg_match(self::UUID_RE, $uid) !== 1)
                throw new ApiError(400, 'bad_request', "neplatná kolekce nebo uid: $coll/$uid");
            $deleted = (bool)($r['deleted'] ?? false);
            $data = null;
            if (isset($r['data'])) {
                if (!is_string($r['data'])) throw new ApiError(422, 'bad_request', 'neplatné data');
                $data = $this->b64($r['data'], null, 'data');
                if (strlen($data) > self::MAX_RECORD) throw new ApiError(413, 'record_too_large');
                if (!Util::looksEncrypted($data, Util::KIND_RECORD)) throw new ApiError(400, 'not_encrypted', "$coll/$uid není šifrovaný záznam");
            } elseif (!$deleted) {
                throw new ApiError(400, 'bad_request', 'chybí data');
            }
            $prepared[] = [$coll, $uid, (int)($r['baseSeq'] ?? 0), $deleted, $data];
        }
        return $this->tx(function () use ($vaultId, $prepared) {
            $v = $this->row('SELECT seq, used_bytes FROM vaults WHERE id = ?', [$vaultId]);
            $seq = (int)$v['seq'];
            $used = (int)$v['used_bytes'];
            $quota = $this->vaultQuota($vaultId);
            $accepted = [];
            $conflicts = [];
            foreach ($prepared as [$coll, $uid, $base, $deleted, $data]) {
                $cur = $this->row('SELECT seq, deleted, data FROM records WHERE vault_id = ? AND collection = ? AND uid = ?', [$vaultId, $coll, $uid]);
                if (($cur ? (int)$cur['seq'] : 0) !== $base) {
                    $conflicts[] = ['collection' => $coll, 'uid' => $uid, 'seq' => $cur ? (int)$cur['seq'] : 0,
                        'deleted' => $cur ? (bool)$cur['deleted'] : true,
                        'data' => $cur && $cur['data'] !== null ? Util::b64e($cur['data']) : null];
                    continue;
                }
                $delta = strlen($data ?? '') - strlen($cur['data'] ?? '');
                if ($quota && $delta > 0 && $used + $delta > $quota) throw new ApiError(413, 'quota_exceeded');
                $seq++;
                $used += $delta;
                $this->exec('INSERT INTO records (vault_id, collection, uid, seq, deleted, data, updated) VALUES (?,?,?,?,?,?,?) '
                    . 'ON CONFLICT (vault_id, collection, uid) DO UPDATE SET seq = excluded.seq, deleted = excluded.deleted, '
                    . 'data = excluded.data, updated = excluded.updated',
                    [$vaultId, $coll, $uid, $seq, $deleted, $data === null ? null : new Bin($data), time()]);
                $accepted[] = ['collection' => $coll, 'uid' => $uid, 'seq' => $seq];
            }
            $this->exec('UPDATE vaults SET seq = ?, used_bytes = ? WHERE id = ?', [$seq, $used, $vaultId]);
            return ['seq' => $seq, 'accepted' => $accepted, 'conflicts' => $conflicts];
        });
    }

    private function changes(string $vaultId): array
    {
        $vault = $this->member($vaultId);
        $since = $this->queryInt('since', 0, 0, PHP_INT_MAX);
        $limit = $this->queryInt('limit', 500, 1, self::MAX_PUSH);
        if ($since && $since < (int)$vault['purged_seq']) {
            // klient byl offline déle, než se drží smazané záznamy → musí stáhnout vše a porovnat
            return ['reset' => true, 'seq' => $vault['seq'], 'records' => [], 'hasMore' => false];
        }
        $rows = $this->rows('SELECT collection, uid, seq, deleted, data FROM records WHERE vault_id = ? AND seq > ? ORDER BY seq LIMIT ?', [$vaultId, $since, $limit + 1]);
        $more = count($rows) > $limit;
        $rows = array_slice($rows, 0, $limit);
        return ['reset' => false, 'seq' => $vault['seq'], 'hasMore' => $more, 'records' => array_map(fn ($r) => [
            'collection' => $r['collection'], 'uid' => $r['uid'], 'seq' => $r['seq'], 'deleted' => (bool)$r['deleted'],
            'data' => $r['data'] !== null ? Util::b64e($r['data']) : null], $rows)];
    }

    // ---------- soubory ----------

    private function blobFile(string $vaultId, string $fid): string
    {
        return $this->cfg->blobPath() . "/$vaultId/" . substr($fid, 0, 2) . "/$fid";
    }

    private function checkFid(string $fid): void
    {
        if (preg_match(self::FILE_ID_RE, $fid) !== 1) throw new ApiError(400, 'bad_request', 'fileId = 64 hex znaků');
    }

    private function listBlobs(string $vaultId): array
    {
        $this->member($vaultId);
        return ['blobs' => $this->rows('SELECT id, size FROM blobs WHERE vault_id = ?', [$vaultId])];
    }

    private function putBlob(string $vaultId, string $fid): array
    {
        $this->member($vaultId);
        $this->checkFid($fid);
        if (!$this->filesEnabled()) throw new ApiError(403, 'files_disabled', 'server nepřijímá soubory, synchronizují se jen data');
        $limit = $this->cfg->max_upload_mb * 1024 * 1024;
        if ((int)($_SERVER['CONTENT_LENGTH'] ?? 0) > $limit) throw new ApiError(413, 'too_large');
        $in = fopen('php://input', 'rb');
        $data = $in ? (string)stream_get_contents($in, $limit + 1) : '';
        if (strlen($data) > $limit) throw new ApiError(413, 'too_large');
        if (!Util::looksEncrypted(substr($data, 0, Util::HEADER + Util::SS_ABYTES), Util::KIND_FILE)) throw new ApiError(400, 'not_encrypted', 'soubor není šifrovaný');
        return $this->tx(function () use ($vaultId, $fid, $data) {
            if ($this->one('SELECT 1 FROM blobs WHERE vault_id = ? AND id = ?', [$vaultId, $fid])) return ['ok' => true, 'existed' => true];
            $used = (int)$this->one('SELECT used_bytes FROM vaults WHERE id = ?', [$vaultId]);
            $quota = $this->vaultQuota($vaultId);
            if ($quota && $used + strlen($data) > $quota) throw new ApiError(413, 'quota_exceeded');
            $path = $this->blobFile($vaultId, $fid);
            if (!is_dir(dirname($path))) mkdir(dirname($path), 0700, true);
            file_put_contents("$path.tmp", $data);
            rename("$path.tmp", $path);
            $this->exec('INSERT INTO blobs (vault_id, id, size, created) VALUES (?,?,?,?)', [$vaultId, $fid, strlen($data), time()]);
            $this->exec('UPDATE vaults SET used_bytes = used_bytes + ? WHERE id = ?', [strlen($data), $vaultId]);
            return ['ok' => true, 'existed' => false];
        });
    }

    private function getBlob(string $vaultId, string $fid): ?array
    {
        $this->member($vaultId);
        $this->checkFid($fid);
        $path = $this->blobFile($vaultId, $fid);
        if (!is_file($path)) throw new ApiError(404, 'not_found');
        header('Content-Type: application/octet-stream');
        header('Content-Length: ' . filesize($path));
        readfile($path);
        return null;
    }

    private function headBlob(string $vaultId, string $fid): ?array
    {
        $this->member($vaultId);
        $this->checkFid($fid);
        $size = $this->one('SELECT size FROM blobs WHERE vault_id = ? AND id = ?', [$vaultId, $fid]);
        if ($size === null) {
            http_response_code(404);
            return null;
        }
        header('Content-Length: ' . $size);
        return null;
    }

    // ---------- veřejné odkazy (faktury) ----------

    private const MAX_PUBLIC_DOCS = 1000;

    /** Nahraje nebo přepíše šifrovaný dokument pro veřejný odkaz. ?expires= unixový čas konce platnosti. */
    private function putPublic(string $vaultId, string $id): array
    {
        $this->member($vaultId);
        $in = fopen('php://input', 'rb');
        $data = $in ? (string)stream_get_contents($in, self::MAX_RECORD + 1) : '';
        if (strlen($data) > self::MAX_RECORD) throw new ApiError(413, 'record_too_large');
        if (!Util::looksEncrypted($data, Util::KIND_PUBLIC)) throw new ApiError(400, 'not_encrypted', 'dokument není šifrovaný');
        $exp = isset($_GET['expires']) && $_GET['expires'] !== '' ? (int)$_GET['expires'] : null;
        return $this->tx(function () use ($vaultId, $id, $data, $exp) {
            $owner = $this->one('SELECT vault_id FROM public_docs WHERE id = ?', [$id]);
            if ($owner !== null && $owner !== false && $owner !== $vaultId) throw new ApiError(409, 'conflict', 'odkaz patří jinému trezoru');
            if ($owner === null || $owner === false) {
                if ((int)$this->one('SELECT COUNT(*) FROM public_docs WHERE vault_id = ?', [$vaultId]) >= self::MAX_PUBLIC_DOCS)
                    throw new ApiError(413, 'too_many', 'příliš mnoho veřejných odkazů');
                $this->exec('INSERT INTO public_docs (id, vault_id, data, expires, updated) VALUES (?,?,?,?,?)',
                    [$id, $vaultId, new Bin($data), $exp, time()]);
            } else {
                $this->exec('UPDATE public_docs SET data = ?, expires = ?, updated = ? WHERE id = ?', [new Bin($data), $exp, time(), $id]);
            }
            return ['ok' => true];
        });
    }

    private function deletePublic(string $vaultId, string $id): array
    {
        $this->member($vaultId);
        $this->exec('DELETE FROM public_docs WHERE id = ? AND vault_id = ?', [$id, $vaultId]);
        return ['ok' => true];
    }

    /** Veřejné čtení bez přihlášení: server vrací jen šifrovaná data, klíč zná jen ten, kdo má odkaz. */
    private function getPublic(string $id): ?array
    {
        $row = $this->row('SELECT data, expires, updated FROM public_docs WHERE id = ?', [$id]);
        if ($row === null) throw new ApiError(404, 'not_found', 'odkaz neexistuje nebo byl zrušen');
        if ($row['expires'] !== null && (int)$row['expires'] < time()) throw new ApiError(410, 'expired', 'platnost odkazu vypršela');
        $data = (string)$row['data'];
        header('Content-Type: application/octet-stream');
        header('Cache-Control: no-store');
        header('X-Robots-Tag: noindex');
        header('X-Updated: ' . (int)$row['updated']);
        header('Content-Length: ' . strlen($data));
        echo $data;
        return null;
    }

    private function deleteBlob(string $vaultId, string $fid): array
    {
        $this->member($vaultId);
        $this->checkFid($fid);
        $this->tx(function () use ($vaultId, $fid) {
            $size = $this->one('SELECT size FROM blobs WHERE vault_id = ? AND id = ?', [$vaultId, $fid]);
            if ($size !== null) {
                $this->exec('DELETE FROM blobs WHERE vault_id = ? AND id = ?', [$vaultId, $fid]);
                $this->exec('UPDATE vaults SET used_bytes = MAX(0, used_bytes - ?) WHERE id = ?', [(int)$size, $vaultId]);
            }
        });
        @unlink($this->blobFile($vaultId, $fid));
        return ['ok' => true];
    }

    // ---------- administrace (jen admin; obsah dat je šifrovaný, admin vidí jen čísla) ----------

    /** Funkce, kterou hosting nevypnul (disable_functions). */
    private static function can(string $fn): bool
    {
        return function_exists($fn) && !in_array($fn, array_map('trim', explode(',', (string)ini_get('disable_functions'))), true);
    }

    private static function dirSize(string $dir): int
    {
        if (!is_dir($dir)) return 0;
        $total = 0;
        try {
            foreach (new \RecursiveIteratorIterator(new \RecursiveDirectoryIterator($dir, \FilesystemIterator::SKIP_DOTS)) as $f) $total += $f->getSize();
        } catch (\Throwable) {
        }
        return $total;
    }

    private function adminOverview(): array
    {
        $this->admin();
        $db = $this->cfg->dbPath();
        $dbBytes = (is_file($db) ? filesize($db) : 0) + (is_file("$db-wal") ? filesize("$db-wal") : 0);
        $day = time() - 86400;
        $msg = $this->setting('message');
        return [
            'name' => $this->cfg->name, 'version' => self::VERSION, 'api' => self::API_VERSION, 'mode' => $this->cfg->mode,
            'registration' => $this->registrationState(), 'registrationConfig' => $this->cfg->registration,
            'started' => (int)$this->setting('installed', (string)time()), 'startedIsInstall' => true, 'now' => time(),
            'runtime' => 'PHP ' . PHP_VERSION, 'os' => PHP_OS_FAMILY . (self::can('php_uname') ? ' ' . php_uname('r') : ''),
            'dataDir' => $this->cfg->dataPath(), 'dbBytes' => $dbBytes, 'blobBytes' => self::dirSize($this->cfg->blobPath()),
            'diskFree' => self::can('disk_free_space') ? (int)(@disk_free_space($this->cfg->dataPath()) ?: 0) : 0,
            'diskTotal' => self::can('disk_total_space') ? (int)(@disk_total_space($this->cfg->dataPath()) ?: 0) : 0,
            'defaultQuotaMb' => $this->cfg->default_quota_mb, 'maxUploadMb' => $this->cfg->max_upload_mb,
            'users' => (int)$this->one('SELECT COUNT(*) FROM users'), 'blockedUsers' => (int)$this->one('SELECT COUNT(*) FROM users WHERE blocked = 1'),
            'vaults' => (int)$this->one('SELECT COUNT(*) FROM vaults'), 'usedBytes' => (int)$this->one('SELECT COALESCE(SUM(used_bytes), 0) FROM vaults'),
            'records' => (int)$this->one('SELECT COUNT(*) FROM records WHERE deleted = 0'), 'blobs' => (int)$this->one('SELECT COUNT(*) FROM blobs'),
            'sessions' => (int)$this->one('SELECT COUNT(*) FROM sessions WHERE refresh_exp > ?', [time()]),
            'activeUsers24h' => (int)$this->one('SELECT COUNT(DISTINCT user_id) FROM sessions WHERE last_seen > ?', [$day]),
            'failedLogins24h' => (int)$this->one('SELECT COUNT(*) FROM login_log WHERE ok = 0 AND ts > ?', [$day]),
            'invitesOpen' => (int)$this->one('SELECT COUNT(*) FROM invites WHERE used_by IS NULL AND expires > ?', [time()]),
            'message' => $msg, 'messageLevel' => $this->setting('messageLevel', 'info'),
            'files' => $this->filesEnabled(), 'filesConfig' => $this->cfg->files_enabled,
        ];
    }

    private function adminUsers(): array
    {
        $me = $this->admin();
        $rows = $this->rows(
            "SELECT u.id, u.email, u.is_admin, u.blocked, u.totp_enabled, u.quota_mb, u.created, "
            . "(SELECT COALESCE(SUM(v.used_bytes), 0) FROM members m JOIN vaults v ON v.id = m.vault_id WHERE m.user_id = u.id AND m.role = 'owner') AS used, "
            . "(SELECT COUNT(*) FROM records r JOIN members m ON m.vault_id = r.vault_id WHERE m.user_id = u.id AND m.role = 'owner' AND r.deleted = 0) AS records, "
            . "(SELECT COUNT(*) FROM blobs b JOIN members m ON m.vault_id = b.vault_id WHERE m.user_id = u.id AND m.role = 'owner') AS blobs, "
            . "(SELECT MAX(last_seen) FROM sessions s WHERE s.user_id = u.id) AS last_seen, "
            . "(SELECT COUNT(*) FROM sessions s WHERE s.user_id = u.id AND s.refresh_exp > ?) AS sessions, "
            . "(SELECT MAX(ts) FROM login_log l WHERE l.user_id = u.id AND l.ok = 1) AS last_login "
            . "FROM users u ORDER BY u.id", [time()]);
        return ['users' => array_map(fn ($r) => [
            'id' => $r['id'], 'email' => $r['email'], 'admin' => (bool)$r['is_admin'], 'blocked' => (bool)$r['blocked'],
            'totp' => (bool)$r['totp_enabled'], 'quotaMb' => $r['quota_mb'], 'quotaBytes' => $this->quotaBytes($r),
            'usedBytes' => $r['used'], 'records' => $r['records'], 'blobs' => $r['blobs'], 'created' => $r['created'],
            'lastSeen' => $r['last_seen'], 'lastLogin' => $r['last_login'], 'sessions' => $r['sessions'],
            'me' => $r['id'] === $me['id']], $rows)];
    }

    private function adminUserChange(string $id): array
    {
        $me = $this->admin();
        $uid = (int)$id;
        if (!$this->one('SELECT 1 FROM users WHERE id = ?', [$uid])) throw new ApiError(404, 'not_found');
        $b = $this->body();
        $blocked = $b['blocked'] ?? null;
        $admin = $b['admin'] ?? null;
        if ($uid === $me['id'] && ($blocked === true || $admin === false))
            throw new ApiError(400, 'bad_request', 'sám sebe zablokovat ani odebrat si správu nejde');
        $this->tx(function () use ($uid, $b, $blocked, $admin) {
            if ($blocked !== null) {
                $this->exec('UPDATE users SET blocked = ? WHERE id = ?', [(bool)$blocked, $uid]);
                if ($blocked) $this->exec('DELETE FROM sessions WHERE user_id = ?', [$uid]);
            }
            if ($admin !== null) $this->exec('UPDATE users SET is_admin = ? WHERE id = ?', [(bool)$admin, $uid]);
            if (!empty($b['setQuota'])) {
                $q = $b['quotaMb'] ?? null;
                if ($q !== null && (!is_int($q) || $q < -1)) throw new ApiError(400, 'bad_request', 'kvóta: -1 = výchozí, 0 = bez limitu, jinak MB');
                $this->exec('UPDATE users SET quota_mb = ? WHERE id = ?', [$q === null || $q === -1 ? null : $q, $uid]);
            }
        });
        return ['ok' => true];
    }

    private function adminLogoutUser(string $id): array
    {
        $me = $this->admin();
        $this->exec('DELETE FROM sessions WHERE user_id = ? AND id != ?', [(int)$id, $me['session_id']]);
        return ['ok' => true];
    }

    private function adminDeleteUser(string $id): array
    {
        $me = $this->admin();
        if ((int)$id === $me['id']) throw new ApiError(400, 'bad_request', 'vlastní účet smaž v nastavení účtu');
        if (!$this->one('SELECT 1 FROM users WHERE id = ?', [(int)$id])) throw new ApiError(404, 'not_found');
        $this->deleteUser((int)$id);
        return ['ok' => true];
    }

    private function adminSettings(): array
    {
        $this->admin();
        $b = $this->body();
        if (isset($b['message'])) {
            if (!is_string($b['message']) || mb_strlen($b['message']) > 1000) throw new ApiError(400, 'bad_request', 'oznámení může mít nejvýš 1000 znaků');
            $this->putSetting('message', trim($b['message']));
        }
        if (isset($b['messageLevel'])) {
            if (!in_array($b['messageLevel'], ['info', 'warn'], true)) throw new ApiError(400, 'bad_request', 'messageLevel: info / warn');
            $this->putSetting('messageLevel', $b['messageLevel']);
        }
        if (isset($b['registration'])) {
            if ($this->cfg->mode !== 'multi') throw new ApiError(400, 'bad_request', 'registraci jde měnit jen v režimu multi');
            if (!in_array($b['registration'], ['open', 'invite', 'closed'], true)) throw new ApiError(400, 'bad_request', 'registration: open / invite / closed');
            $this->putSetting('registration', $b['registration']);
        }
        if (isset($b['files'])) $this->putSetting('files', $b['files'] ? '1' : '0');
        return ['ok' => true];
    }

    // ---------- pravidla pro daně podle roků (částky, vzorce, šablony souborů); píše je správce, server jim nerozumí ----------

    /** @return array<int, \stdClass> rok => {data, draft, updated}; objekty zůstanou objekty i prázdné */
    private function taxYearRows(): array
    {
        $out = [];
        foreach ($this->rows("SELECT key, value FROM server_settings WHERE key LIKE 'taxYear.%' ORDER BY key") as $r) $out[(int)substr($r['key'], 8)] = json_decode($r['value']);
        return $out;
    }

    private function taxYears(): array
    {
        $this->auth();
        $out = [];
        foreach ($this->taxYearRows() as $y => $v) if ($v->data !== null) $out[] = ['year' => $y, 'data' => $v->data];
        return ['years' => $out];
    }

    private function adminTaxYears(): array
    {
        $this->admin();
        $out = [];
        foreach ($this->taxYearRows() as $y => $v) $out[] = ['year' => $y, 'data' => $v->data, 'draft' => $v->draft, 'updated' => $v->updated];
        return ['years' => $out];
    }

    private function taxYearKey(string $year): string
    {
        if ((int)$year < 2026 || (int)$year > 2100) throw new ApiError(400, 'bad_request', 'rok 2026 až 2100');
        return "taxYear.$year";
    }

    private function adminTaxYearPut(string $year): array
    {
        $this->admin();
        $key = $this->taxYearKey($year);
        $b = json_decode((string)file_get_contents('php://input'));
        if (!$b instanceof \stdClass || !($b->data ?? null) instanceof \stdClass) throw new ApiError(422, 'bad_request', 'data musí být JSON objekt');
        $publish = ($b->publish ?? false) === true;
        $old = json_decode($this->setting($key, '{}'));
        $value = json_encode(['data' => $publish ? $b->data : ($old->data ?? null), 'draft' => $publish ? null : $b->data, 'updated' => time()], JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
        if (strlen($value) > 2 * 1024 * 1024) throw new ApiError(413, 'too_large', 'pravidla roku jsou moc velká');
        $this->putSetting($key, $value);
        return ['ok' => true];
    }

    private function adminTaxYearDelete(string $year): array
    {
        $this->admin();
        $this->exec('DELETE FROM server_settings WHERE key = ?', [$this->taxYearKey($year)]);
        return ['ok' => true];
    }

    // ---------- aktualizace serveru a webu podepsaným zipem (Updater.php) ----------

    private function updateStatus(): array
    {
        $this->admin();
        $t = $this->deployToken();
        return [...(new Updater($this->cfg))->status(), 'deploy' => $t ? ['created' => $t['created'], 'lastUsed' => $t['lastUsed']] : null];
    }

    private function updateCheck(): array
    {
        $this->admin();
        return (new Updater($this->cfg))->stage($this->zipBody());
    }

    private function zipBody(): string
    {
        $zip = (string)file_get_contents('php://input');
        if ($zip === '' && (int)($_SERVER['CONTENT_LENGTH'] ?? 0) > 0)
            throw new ApiError(413, 'too_large', 'Hosting tak velký soubor nepřijme (post_max_size = ' . ini_get('post_max_size') . ').');
        return $zip;
    }

    private function updateInstall(): array
    {
        $this->confirmPassword($this->admin());
        return (new Updater($this->cfg))->install((string)$this->str('id', true, 64));
    }

    private function updateRollback(): array
    {
        $this->confirmPassword($this->admin());
        return (new Updater($this->cfg))->rollback();
    }

    // Token pro nasazení ze skriptu (scripts/pack_server.py deploy): umí jen zjistit verzi a nainstalovat podepsaný balík.
    // Uložený je jen hash; platí, dokud je jeho autor správce.

    /** @return array<string, mixed>|null */
    private function deployToken(): ?array
    {
        $t = json_decode($this->setting('deployToken'), true);
        return is_array($t) ? $t : null;
    }

    private function deployTokenCreate(): array
    {
        $u = $this->admin();
        $this->confirmPassword($u);
        $token = 'adt_' . Util::newToken();
        $this->putSetting('deployToken', (string)json_encode(['hash' => bin2hex(Util::tokenHash($token)), 'user' => (int)$u['id'], 'created' => time(), 'lastUsed' => null]));
        return ['token' => $token];
    }

    private function deployTokenDelete(): array
    {
        $this->admin();
        $this->putSetting('deployToken', '');
        return ['ok' => true];
    }

    /** @return array<string, mixed> */
    private function deployer(): array
    {
        $t = $this->deployToken();
        $given = $this->bearer();
        if ($t && $given !== '' && hash_equals((string)$t['hash'], bin2hex(Util::tokenHash($given)))
            && $this->one('SELECT 1 FROM users WHERE id = ? AND is_admin = 1 AND blocked = 0', [(int)$t['user']])) return $t;
        if (!$this->allow('login:' . $this->clientIp(), 30, 60)) throw new ApiError(429, 'rate_limited');
        throw new ApiError(401, 'unauthorized', 'Token pro nasazení neplatí.');
    }

    private function deployStatus(): array
    {
        $this->deployer();
        return array_intersect_key((new Updater($this->cfg))->status(), array_flip(['target', 'version', 'problems', 'failed']));
    }

    private function deploy(): array
    {
        $t = $this->deployer();
        $ok = false;
        try {
            $up = new Updater($this->cfg);
            $out = $up->install((string)$up->stage($this->zipBody())['id']);
            $ok = true;
            return $out;
        } finally {
            $this->putSetting('deployToken', (string)json_encode([...$t, 'lastUsed' => time()]));
            $this->log((int)$t['user'], $ok, 'deploy');
        }
    }

    /** Ukradená relace nestačí: instalace mění program serveru, proto znovu heslo. @param array<string, mixed> $u */
    private function confirmPassword(array $u): void
    {
        if (!$this->allow('login:' . $this->clientIp(), 30, 60) || !$this->allow('email:' . mb_strtolower((string)$u['email']), 10, 60))
            throw new ApiError(429, 'rate_limited');
        $ok = hash_equals((string)$u['auth_hash'], Util::sha256($this->b64($this->str('authKey'), 32, 'authKey')));
        $this->log((int)$u['id'], $ok, 'update');
        if (!$ok) throw new ApiError(403, 'bad_password', 'Heslo nesedí.');
    }

    private function adminInvites(): array
    {
        $this->admin();
        $rows = $this->rows('SELECT rowid AS id, note, created, expires, used_by, (SELECT email FROM users WHERE id = used_by) AS used_email FROM invites ORDER BY created DESC');
        return ['invites' => array_map(fn ($r) => ['id' => $r['id'], 'note' => $r['note'], 'created' => $r['created'], 'expires' => $r['expires'],
            'usedBy' => $r['used_email'] ?? ($r['used_by'] ? '#' . $r['used_by'] : null)], $rows)];
    }

    private function adminInviteCreate(): array
    {
        $this->admin();
        $days = $this->body()['days'] ?? 14;
        if (!is_int($days) || $days < 1 || $days > 365) throw new ApiError(400, 'bad_request', 'platnost 1–365 dní');
        $note = mb_substr(trim((string)($this->body()['note'] ?? '')), 0, 200);
        $code = substr(Util::newToken(), 0, 16);
        $this->exec('INSERT INTO invites (code_hash, note, created, expires) VALUES (?,?,?,?)', [new Bin(Util::tokenHash($code)), $note, time(), time() + $days * 86400]);
        return ['code' => $code, 'expires' => time() + $days * 86400];
    }

    private function adminInviteDelete(string $id): array
    {
        $this->admin();
        $this->exec('DELETE FROM invites WHERE rowid = ? AND used_by IS NULL', [(int)$id]);
        return ['ok' => true];
    }

    private function adminLogins(): array
    {
        $this->admin();
        $limit = $this->queryInt('limit', 100, 1, 500);
        return ['logins' => $this->rows('SELECT l.ts, l.ip, l.ok, l.kind, u.email FROM login_log l LEFT JOIN users u ON u.id = l.user_id ORDER BY l.ts DESC LIMIT ?', [$limit])];
    }

    // ---------- web (když statické soubory neservíruje přímo Apache / nginx) ----------

    private function serveWeb(string $path): void
    {
        // web_dir, jinak web nahraný přímo do public/ (vedle index.php)
        $root = realpath($this->cfg->web_dir !== '' ? $this->cfg->web_dir : __DIR__ . '/../public');
        if ($root === false) throw new ApiError(404, 'not_found');
        $rel = $path === '/' ? '/index.html' : $path;
        // veřejný odkaz na fakturu /f/<id>: stránka webu; relativní cesty (assets/) z ní míří pod /f/
        if (preg_match('#^/f/[A-Za-z0-9_-]+/?$#', $path) === 1) { $rel = '/index.html'; header('X-Robots-Tag: noindex'); }
        elseif (preg_match('#^/f/(.+)$#', $path, $fm) === 1) $rel = '/' . $fm[1];
        $file = realpath($root . $rel);
        $name = basename($rel);
        if ($file === false || !str_starts_with(str_replace('\\', '/', $file), str_replace('\\', '/', $root) . '/') || !is_file($file)
            || str_starts_with($name, '.') || str_ends_with(strtolower($name), '.php'))
            throw new ApiError(404, 'not_found');
        $types = ['html' => 'text/html; charset=utf-8', 'js' => 'text/javascript', 'mjs' => 'text/javascript', 'css' => 'text/css',
            'json' => 'application/json', 'webmanifest' => 'application/manifest+json', 'svg' => 'image/svg+xml', 'png' => 'image/png',
            'ico' => 'image/x-icon', 'wasm' => 'application/wasm', 'woff2' => 'font/woff2', 'txt' => 'text/plain'];
        $ext = strtolower(pathinfo($file, PATHINFO_EXTENSION));
        header('Content-Type: ' . ($types[$ext] ?? 'application/octet-stream'));
        // index.html vždy ověřit (nová verze webu hned), soubory s hashem v názvu (assets/) cachovat natrvalo
        header('Cache-Control: ' . (str_contains($rel, '/assets/') ? 'public, max-age=31536000, immutable' : 'no-cache'));
        header('Content-Length: ' . filesize($file));
        readfile($file);
    }
}
