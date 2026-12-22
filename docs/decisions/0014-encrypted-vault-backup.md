# ADR 0014 — Encrypted Vault Backup & Restore

- **Date:** 2026-12-16
- **Status:** Accepted

## Context

Kist is now used daily. The vault (`kist.db` + `filesDir/media/`) lives only in the app sandbox, `allowBackup` is `false`, and there was no export. Losing the phone, uninstalling, or losing the release signing key meant losing every memory. Roadmap 4.2 asked for a one-way encrypted export through the Storage Access Framework; the owner also wanted restore, so data can move between phones and between **Kist** and **Kist Dev**.

Constraints: offline and FOSS only, no new dependencies (ADR 0001, AGENTS.md), `raw_memories` and user overlays kept intact (ADR 0002, 0008), JVM-testable logic, Pixel 7 Pro RAM, and vaults that can reach several GB of media.

On the phone the data is already protected by Android file-based encryption and the App lock (roadmap 3.8), so encrypting the live database is not part of this decision. A backup leaves the sandbox, so it is **always** encrypted.

## Decision

1. **One file, user-chosen location.** Local Engine → **09 Backup** writes a single `.kistbackup` file through `ACTION_CREATE_DOCUMENT`, so the user saves it wherever their document providers reach (Drive, Proton Drive, Downloads, a USB stick). Kist talks to no cloud API and has no sync. Restore opens a file through `ACTION_OPEN_DOCUMENT`.
2. **Contents.** A consistent SQLite snapshot (`VACUUM INTO` on Android 11+, copy under an exclusive transaction plus WAL fold on Android 10), every file in `media/`, a manifest, and an allowlist of settings (header style, heavy-enrichment mode). **Left out:** models (large, re-downloadable or importable), the App lock setting (belongs to the phone) and the Hugging Face token (a credential). Everything in the database travels as is, including location and place data, and photos keep their EXIF (GPS included): the owner wants a backup to bring back everything the vault was enriched with. Derived tables travel with the database and stay rebuildable; **Re-index vault** works as before.
3. **Format (`core/engine/backup`, pure JVM).** A 58-byte plaintext header (`KISTBKUP`, format version, KDF id, iterations, salt, chunk size, nonce prefix, key check), then the ZIP archive encrypted with AES-256-GCM in 1 MiB chunks using the STREAM construction: nonce = 7-byte random prefix ‖ 32-bit chunk counter ‖ final-chunk flag, and the header as associated data in every chunk. This keeps memory flat for multi-GB vaults (Android's GCM buffers a whole message on decrypt) and catches reordering, truncation at a chunk boundary, trailing data, and header edits.
4. **Key derivation.** PBKDF2-HMAC-SHA256, 600 000 iterations (OWASP 2023), 16-byte random salt, over the NFC-normalised UTF-8 passphrase, implemented over the platform `Mac` so JVM and every Android provider hash the same bytes. HMAC-derived sub-keys give the AES key and a 16-byte key check, so a wrong passphrase is reported as such instead of as a damaged file. The iteration count is stored per file and can be raised later.
5. **Safe restore.** Restore first decrypts the whole file into a staging folder, refusing any entry outside a closed set of names (no zip slip), then opens the staged database, runs `PRAGMA quick_check`, and refuses a newer schema version. Only after the user confirms a summary (date, source app, counts, what it replaces) does Kist cancel enrichment work, move the live database and media aside, move the backup in, open it once (running any upgrade), and delete the old vault. Any failure moves the old vault back; a crash mid-swap is rolled back at the next start (commit marker). Kist then restarts its process so every screen reads the restored vault and the App lock re-arms.
6. **Passphrase UX.** At least 10 characters, typed twice, with a plain warning that Kist cannot recover it.

Rejected alternatives:
- **Argon2id / scrypt:** stronger against GPU guessing, but not in the platform and would add a native or BouncyCastle dependency. PBKDF2 at 600k with a long passphrase is acceptable for a file the user stores privately; the versioned header allows a later switch.
- **Android Keystore-wrapped key:** the key would die with the phone, which defeats the purpose of a backup.
- **Auto Backup / `allowBackup=true`:** sends the vault to Google, ignores the offline invariant, and cannot be restored into Kist Dev.
- **Encrypting the whole file with one GCM call:** needs the full plaintext in memory on Android.
- **SQLCipher for the live database:** a large native dependency for protection that file-based encryption and the App lock already give.

## Consequences

- The passphrase cannot be recovered. A lost passphrase means a lost backup; the UI says so at every export.
- Backups are one-way snapshots: no sync. Scheduled, incremental backups came later as a separate format on Google Drive (ADR 0031). A restore replaces the whole vault, it does not merge.
- Models must be downloaded or imported again after restoring on a new phone; if the embedding model differs, Local Engine shows the stale index and **Re-index vault** fixes it.
- A backup made by a newer Kist (database or archive version) is refused with an "update Kist first" message.
- The v1 rule "no cloud backup/sync UI" still holds: this is a local file export, and the user picks where the file goes.
