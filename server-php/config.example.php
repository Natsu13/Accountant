<?php
// Zkopíruj jako config.php a uprav. Každou volbu jde přepsat i proměnnou prostředí ACCOUNTANT_<NÁZEV>.
return [
    'name' => 'Accountant server',
    // single = jen pro tebe (registrace se po prvním účtu zavře), multi = víc lidí
    'mode' => 'single',
    // jen multi: open = kdokoli, invite = s pozvánkou (vytvoří admin ve Správě serveru), closed
    'registration' => 'invite',
    // data (databáze a šifrované soubory) – nejlépe MIMO složku viditelnou z webu
    'data_dir' => __DIR__ . '/data',
    // za reverzní proxy (Caddy, nginx, Cloudflare): brát IP a https z X-Forwarded-*
    'trust_proxy' => false,
    'max_upload_mb' => 25,
    // false = server přijímá jen data, ne soubory (fotky účtenek, přílohy); jde změnit i ve Správě serveru
    'files_enabled' => true,
    // místo na uživatele v MB, 0 = bez limitu (admin může změnit každému zvlášť)
    'default_quota_mb' => 2048,
    'tombstone_days' => 90,
    'access_ttl_s' => 3600,
    'refresh_ttl_days' => 90,
    // sestavený web (webapp/dist), když ho nenakopíruješ přímo do public/
    'web_dir' => '',
    // aktualizace zipem ze Správy serveru: '' = vypnout (jinak platí klíč vydavatele, viz README)
    // 'update_key' => '',
];
