<?php
declare(strict_types=1);

namespace Accountant;

/** Chyba API: {"error": code, "message": text} se stavem HTTP. */
final class ApiError extends \Exception
{
    public function __construct(public int $status, public string $errorCode, string $message = '')
    {
        parent::__construct($message !== '' ? $message : $errorCode);
    }
}

/** Binární hodnota pro SQLite (ukládá se jako BLOB, stejně jako bytes v Pythonu). */
final class Bin
{
    public function __construct(public string $v) {}
}

final class Util
{
    // ---------- šifrovací formát v1 (docs/crypto-format.md): server jen kontroluje hlavičku ----------
    public const VERSION = 0x01;
    public const KIND_RECORD = 0x01;
    public const KIND_WRAP = 0x02;
    public const KIND_FILE = 0x03;
    public const KIND_PUBLIC = 0x04;
    public const HEADER = 2 + 24;
    public const TAG = 16;
    public const SS_ABYTES = 17;
    public const OPS_DEFAULT = 3;
    public const MEM_DEFAULT = 64 * 1024 * 1024;

    public static function looksEncrypted(string $data, int $kind): bool
    {
        $min = match ($kind) {
            self::KIND_RECORD => self::HEADER + self::TAG + 64,
            self::KIND_WRAP => self::HEADER + self::TAG + 32,
            self::KIND_PUBLIC => self::HEADER + self::TAG + 64,
            default => self::HEADER + self::SS_ABYTES,
        };
        return strlen($data) >= $min && ord($data[0]) === self::VERSION && ord($data[1]) === $kind;
    }

    public static function b64e(string $data): string
    {
        return rtrim(strtr(base64_encode($data), '+/', '-_'), '=');
    }

    /** base64url bez paddingu; null při chybě. */
    public static function b64d(string $text): ?string
    {
        if (preg_match('/^[A-Za-z0-9_\-]*={0,2}$/', $text) !== 1) return null;
        $t = strtr(rtrim($text, '='), '-_', '+/');
        $t .= str_repeat('=', (4 - strlen($t) % 4) % 4);
        $out = base64_decode($t, true);
        return $out === false ? null : $out;
    }

    public static function sha256(string $data): string { return hash('sha256', $data, true); }
    public static function newToken(): string { return self::b64e(random_bytes(32)); }
    public static function tokenHash(string $token): string { return self::sha256($token); }

    // ---------- TOTP (RFC 6238, SHA-1, 6 číslic, 30 s) ----------
    private const B32 = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';

    public static function totpSecret(): string
    {
        $bytes = random_bytes(20);
        $bits = '';
        foreach (str_split($bytes) as $c) $bits .= str_pad(decbin(ord($c)), 8, '0', STR_PAD_LEFT);
        $out = '';
        foreach (str_split($bits, 5) as $chunk) $out .= self::B32[bindec(str_pad($chunk, 5, '0'))];
        return $out;
    }

    private static function b32decode(string $s): string
    {
        $s = strtoupper(rtrim($s, '='));
        $bits = '';
        foreach (str_split($s) as $c) {
            $i = strpos(self::B32, $c);
            if ($i === false) return '';
            $bits .= str_pad(decbin($i), 5, '0', STR_PAD_LEFT);
        }
        $out = '';
        foreach (str_split($bits, 8) as $byte) if (strlen($byte) === 8) $out .= chr(bindec($byte));
        return $out;
    }

    public static function totpCode(string $secret, ?float $at = null): string
    {
        $counter = intdiv((int)($at ?? microtime(true)), 30);
        $mac = hash_hmac('sha1', pack('J', $counter), self::b32decode($secret), true);
        $off = ord($mac[19]) & 0x0F;
        $num = (unpack('N', substr($mac, $off, 4))[1] & 0x7FFFFFFF) % 1000000;
        return str_pad((string)$num, 6, '0', STR_PAD_LEFT);
    }

    public static function totpVerify(string $secret, ?string $code): bool
    {
        $code = str_replace(' ', '', trim((string)$code));
        $t = microtime(true);
        $ok = false;
        for ($i = -1; $i <= 1; $i++) $ok = hash_equals(self::totpCode($secret, $t + $i * 30), $code) || $ok;
        return $ok;
    }

    public static function totpUri(string $secret, string $email, string $issuer): string
    {
        return 'otpauth://totp/' . rawurlencode($issuer) . ':' . rawurlencode($email) . '?secret=' . $secret . '&issuer=' . rawurlencode($issuer);
    }
}
