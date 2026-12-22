# ADR 0031 — Encrypted Backup to Google Drive

- **Date:** 2026-12-22
- **Status:** Accepted
- **Changes:** the "no cloud backup" rule of AGENTS.md and ADR 0014

## Context

The backup of ADR 0014 is one encrypted file, made by hand and written in full each time. Kist is used daily, so the newest backup is usually old. A scheduled backup to a folder on the phone was built first. The owner turned it down: it stores everything twice, and it is lost with the phone. What protects a vault is a copy somewhere else, so Kist now has one cloud, for this one purpose.

## Decision

1. **Google Drive, opt-in.** Off until the user signs in. Proton Drive was the owner's first thought, but its Android app offers no folders to other apps and its SDK says it is not ready for third-party production use. The backup code only knows the five operations of `BackupFolder`, so another place is one more class.
2. **Nothing readable leaves the phone.** Everything is encrypted before it is sent, under a passphrase Google never sees. Google can see how many files there are, their sizes, when they were made, and which versions were made by hand.
3. **No Google library.** `core/data/drive/` speaks HTTPS through `HttpURLConnection`. Sign-in uses OAuth for devices: Kist shows a code, the user enters it on Google's page. It needs no Play services and no redirect back into the app, and one client id serves Kist and Kist Dev. The only scope is `drive.file`: files Kist made itself.
4. **The client id is the builder's.** `kist.google.clientId` and `kist.google.clientSecret` come from `local.properties` and are not in the repository. A build without them says so and has no sign-in. (Google calls the second one a secret, but anything inside an APK can be read; it protects nothing by itself.)
5. **Layout** in `Kist backup/` (`Kist Dev backup/` for the dev build) on Drive:

   ```
   key.kistkey                                   the random folder key, sealed with the passphrase
   files/<32 hex>.kistfile                       one encrypted photo or file, written once
   kist-2026-12-22-031500-<bytes>.kistversion    database, settings and the list of files, one per run
   kist-…-<bytes>-hand.kistversion               the same, made by hand
   ```
6. **Photos once, database every time.** Media files are immutable and their names are never reused, so name and size identify the content without reading it. The stored name is an HMAC of both, so it does not show when a photo was taken. A run writes missing files first and the version last. An automatic run without changes writes no version. No second copy stays on the phone; only the newest version is built in the cache before it is sent.
7. **Encryption.** The same AES-256-GCM chunk format as ADR 0014. The header's KDF id 2 means the file key is derived from the folder key, a per-file salt and what the file is (its stored name, or "version"), so files cannot be swapped for one another. The folder key is 32 random bytes in `key.kistkey`, itself an ordinary passphrase-sealed stream.
8. **No passphrase at night.** The folder key and Google's refresh token are kept on the phone, wrapped by non-exportable Android Keystore keys that need no unlock. The passphrase is never stored. None of this travels in a backup.
9. **When.** A daily WorkManager job on Wi-Fi while charging, and "Back up now" on any network. No foreground service: Android may stop a worker after about ten minutes, and the next run goes on with the files that are missing. Uploads are resumable, 8 MiB at a time.
10. **What the user sees.** One page shows whether it runs by itself, where to, when it last ran, what is wrong and the key that solves it, and one list of all backups with *Automatic*, *By hand* or *By hand, as a file*.
11. **Versions.** One made by hand stays until the user deletes it. Of the automatic ones: every version of the newest day, the last of 7 days, and the last of 4 weeks, counting only days and weeks that have one. Files that no kept version needs are deleted after that, and only when every kept version could be read. An empty vault makes no version, so a new phone cannot push out the real ones. Only files with Kist's own names are ever deleted.
12. **Interrupted writes.** The size of a version is in its name and the encrypted size of a file is known beforehand. Anything with another size counts as missing and is written again.
13. **Restore.** Sign in on the new phone, enter the passphrase, tap a version. Then come the staging, checks, confirmation and swap of ADR 0014. A missing or damaged photo is counted in the confirmation instead of blocking everything else.

Rejected alternatives:
- **A folder on the phone, synced by another app:** two copies on the phone, and useless without that other app.
- **Google Sign-In / Play services:** closed source, against ADR 0001, and absent on de-Googled phones.
- **A redirect back into the app (custom URI scheme):** Google's documentation says custom schemes are no longer supported on Android.
- **Uploading full `.kistbackup` files:** sends every photo again each day.
- **Storing the passphrase:** a leak would expose something the user may use elsewhere.

## Consequences

- Kist's own network traffic grows by one opt-in destination. `docs/rules/foss-and-offline-invariants.md` says what it may send.
- Losing the passphrase and the phone means losing the backup, as before.
- While the Google project is in "Testing", Google ends the sign-in after 7 days, so it has to be published.
- Two phones should not back up to the same account with the same Kist at the same time: each could prune files the other is about to refer to.
- A deleted photo leaves the backup after about four weeks, or later when a backup made by hand still has it.
- Who gets into the Google account can delete backups or put an older version back, but cannot read or forge one.
