# Šifrovací formát v1

Závazná specifikace pro všechny klienty (Android, web Compose, web TS) a nástroje serveru (`verify`).
Ověřuje se testovacími vektory v [`crypto-vectors-v1.json`](crypto-vectors-v1.json), které generuje
referenční implementace v Pythonu (`server/accountant_server/crypto.py`).

Všechny primitivy jsou z libsodium (k dispozici v Kotlinu, JS/WASM, Pythonu i PHP).

## Klíče

| Klíč | Délka | Původ |
|---|---|---|
| `MK` hlavní klíč trezoru | 32 B | náhodný při založení trezoru, nikdy neopustí klienta nezašifrovaný |
| `authKey` | 32 B | `Argon2id(heslo)[0:32]`, posílá se serveru místo hesla |
| `kek` | 32 B | `Argon2id(heslo)[32:64]`, šifruje `MK` |
| `RK` klíč pro obnovení | 32 B | náhodný, ukáže se uživateli (text / QR) |
| `recordKey` | 32 B | `crypto_kdf_derive_from_key(32, 1, "acctkey1", MK)` |
| `fileKey` | 32 B | `crypto_kdf_derive_from_key(32, 2, "acctkey1", MK)` |
| `fileIdKey` | 32 B | `crypto_kdf_derive_from_key(32, 3, "acctkey1", MK)` |

### Odvození z hesla
- `crypto_pwhash` Argon2id13, výstup 64 B, sůl 16 B (náhodná na uživatele, uložená na serveru).
- Výchozí parametry: `opslimit = 3`, `memlimit = 64 MiB` (67 108 864 B). Parametry se ukládají
  na serveru spolu se solí (`kdf: {alg: "argon2id13", ops, mem, salt}`), aby šly později zvýšit.
- Heslo se před hashováním normalizuje na Unicode NFC a kóduje UTF-8.
- Server `authKey` neukládá: ukládá `SHA-256(authKey)` a porovnává v konstantním čase.
  `authKey` je vysokoentropický, další Argon2 na serveru není potřeba (šetří server).

## Obálka (envelope)

```
[0]      verze = 0x01
[1]      druh  (0x01 záznam, 0x02 obal klíče, 0x03 soubor)
[2..26)  nonce 24 B (náhodný)
[26..)   XChaCha20-Poly1305-IETF ciphertext + 16 B tag
AAD = bajty [0..2) || UTF-8(kontext)
```

Kontext váže šifrový text na místo, kam patří — server nemůže balíčky prohodit.

### 0x01 Záznam
- Klíč `recordKey`, kontext `rec:<vaultId>:<collection>:<uid>`.
- Plaintext = `pad64(UTF-8 JSON záznamu)`.
- `pad64`: ISO/IEC 7816-4 — připojí `0x80` a pak `0x00`, dokud délka není násobek 64.
  Při čtení se odstraní koncové nuly a jedno `0x80`; jiný konec = chyba.

### 0x02 Obal klíče
- Plaintext = `MK` (32 B).
- Heslem: klíč `kek`, kontext `wrap:password:<vaultId>`.
- Obnovovacím klíčem: klíč `RK`, kontext `wrap:recovery:<vaultId>`.

### 0x03 Soubor (účtenky, přílohy)
```
[0] 0x01  [1] 0x03  [2..26) hlavička secretstream (24 B)  [26..) bloky
```
- `crypto_secretstream_xchacha20poly1305`, klíč `fileKey`.
- Plaintext po blocích 65 536 B (poslední může být kratší i prázdný), každý blok má +17 B.
  Poslední blok má tag `FINAL`, ostatní `MESSAGE`. Konec bez `FINAL` = zkrácený soubor = chyba.
- AD každého bloku = UTF-8 `file:<fileId>`.
- Soubory se nezarovnávají (`pad64` ne).

### ID souboru
`fileId = hex(crypto_generichash(32, plaintext, key = fileIdKey))` — 64 malých hex znaků.
Stejný obsah = stejné ID (deduplikace), server z ID nic nezjistí.

## Klíč pro obnovení

- Bajty: `RK (32 B) || BLAKE2b-256(RK)[0:2]` (kontrolní součet, `crypto_generichash` bez klíče) = 34 B.
- Kódování Crockford Base32 (`0123456789ABCDEFGHJKMNPQRSTVWXYZ`), MSB první, poslední znak doplněn
  nulovými bity → **55 znaků**.
- Zobrazení: skupiny po 5 znacích oddělené `-` (11 skupin).
- Čtení: velká písmena, ignorovat `-` a mezery, `I`/`L` → `1`, `O` → `0`; jiný znak, jiná délka
  nebo špatný kontrolní součet = chyba.
- QR: `ACCTRK1:` + 55 znaků bez pomlček (vejde se do alfanumerického režimu QR).
- **Ověření při obnově:** `recoveryAuth = crypto_generichash(32, "acct-recovery-auth", key = RK)`.
  Server ukládá `SHA-256(recoveryAuth)`; kdo ho předloží, dostane `wrap:recovery` obal a smí nastavit
  nové heslo. Z `recoveryAuth` nejde zpětně získat `RK`.

## Kódování v API
Binární data (obálky, soli, `authKey`) se v JSON přenášejí jako base64url bez `=`.

## Kontrola serverem (`verify`)
Každý uložený záznam a soubor musí začínat `0x01` a známým druhem a mít minimální délku
(záznam a obal 26 + 16 + 64 / 26 + 16 + 32 B, soubor 26 + 17 B). Cokoliv jiného je nalezený nešifrovaný
nebo poškozený obsah.

## Verze
Nová verze formátu = nový bajt `[0]`. Klient, který verzi nezná, záznam nečte ani nepřepisuje.
