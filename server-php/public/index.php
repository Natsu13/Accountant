<?php
declare(strict_types=1);

// Vstupní bod: všechny požadavky sem posílá .htaccess (Apache) nebo try_files (nginx), lokálně `php -S`.
require __DIR__ . '/../src/Util.php';
require __DIR__ . '/../src/Config.php';
require __DIR__ . '/../src/Updater.php';
require __DIR__ . '/../src/App.php';

$path = rawurldecode(parse_url($_SERVER['REQUEST_URI'] ?? '/', PHP_URL_PATH) ?: '/');
// Server ve podsložce (např. https://example.cz/accountant/): odříznout cestu k index.php
$script = str_replace(chr(92), '/', $_SERVER['SCRIPT_NAME'] ?? '');
$base = str_ends_with($script, '/index.php') ? rtrim(dirname($script), '/') : '';
if ($base !== '' && str_starts_with($path, $base . '/')) $path = substr($path, strlen($base));

// Vestavěný server PHP: existující soubory webu vrátit přímo
if (PHP_SAPI === 'cli-server' && $path !== '/' && is_file(__DIR__ . $path)) return false;

try {
    $app = new Accountant\App(Accountant\Config::load());
} catch (Throwable $e) {
    error_log('Accountant: ' . $e);
    http_response_code(500);
    header('Content-Type: application/json');
    echo json_encode(['error' => 'server_error', 'message' => 'server není správně nastavený (viz log)']);
    exit;
}
$app->handle($_SERVER['REQUEST_METHOD'] ?? 'GET', $path);
