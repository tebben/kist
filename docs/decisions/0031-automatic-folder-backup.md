# ADR 0031 — Automatic Backup to a Folder

- **Date:** 2026-12-22
- **Status:** Accepted

## Context

The backup of ADR 0014 is one encrypted file, made by hand and written in full each time. Kist is used daily, so the newest backup is usually old, and rewriting gigabytes of photos every night is not an option. The owner asked for a scheduled backup that does not write everything every time, and that lives happily next to backups made by hand in the same folder.

## Decision

1. **A folder, not a file.** The user picks a folder once (`ACTION_OPEN_DOCUMENT_TREE`, persisted grant). Kist makes `Kist backup/` in it (`Kist Dev backup/` for the dev build):

   ```
   key.kistkey                                   the random folder key, sealed with the passphrase
   files/<32 hex>.kistfile                       one encrypted photo or file, written once
   kist-2026-12-22-031500-<bytes>.kistversion    database, settings and the list of files, one per run
   ```

   Kist still talks to no cloud. Syncing the folder is up to another app.
2. **Photos once, database every time.** Media files are immutable and their names are never reused, so name and size identify the content without reading it. The stored name is an HMAC of both, so the folder does not show when photos were taken. A run writes missing files first and the version last. When the database, settings and file list are the same as in the newest version, no version is written.
3. **Encryption.** The same AES-256-GCM chunk format as ADR 0014. The header's KDF id 2 means the file key is derived from the folder key, a per-file salt and what the file is (its stored name, or "version"), so files cannot be swapped for one another. The folder key is 32 random bytes in `key.kistkey`, itself an ordinary passphrase-sealed stream.
4. **No passphrase at night.** The folder key is kept on the phone, wrapped by a non-exportable Android Keystore key that needs no unlock. The passphrase is never stored. Another phone needs the passphrase. The folder, key and last-run state never travel in a backup.
5. **Schedule.** A daily WorkManager job while charging. No foreground service: Android may stop a worker after about ten minutes, and the next run goes on with the files that are missing. Turning it on makes the first backup right away, with the progress sheet.
6. **By hand and automatic.** "Back up now" runs the same code and adds a version to the same folder. "Make a backup" keeps writing one separate, complete `.kistbackup`. All backups and restores share one lock. Pruning only deletes files with Kist's own version and stored-file names inside its own folder, so an exported file or anything else is never touched.
7. **Versions.** Kept: every version of the newest day, the last of 7 days, and the last of 4 weeks, counting only days and weeks that have one. Files that no kept version needs are deleted after that, and only when every kept version could be read. A deleted photo therefore leaves the backup after about four weeks. An empty vault makes no version, so a new phone cannot push out the real ones.
8. **Interrupted writes.** The size of a version is in its name and the encrypted size of a file is known beforehand. Anything with another size counts as missing and is written again, without needing a rename that not every storage app supports.
9. **Restore.** Pick a version, then the staging, checks, confirmation and swap of ADR 0014. A missing or damaged photo is counted in the confirmation instead of blocking everything else. A folder that already holds a backup asks for its passphrase and is carried on with, for example on a new phone.

Rejected alternatives:
- **Rolling full `.kistbackup` files:** simple, but writes and stores every photo again each day.
- **Storing the passphrase:** a leak would expose something the user may use elsewhere.
- **One pack file that is appended to:** the Storage Access Framework has no dependable append, and sync apps would upload all of it again.
- **A foreground service:** needs an extra permission and a notification for something that can go on the next night.

## Consequences

- Losing the passphrase and the phone means losing the backup, as before.
- A folder on the phone itself does not survive losing the phone; Settings says so.
- Android does not let an app have the Download folder or the root of the storage, and some cloud apps (Google Drive among them) may not offer folders in the picker.
- Two phones should not back up to the same folder at the same time: each could prune files the other is about to refer to.
- Who can write to the folder can delete backups or put an older version back, but cannot read or forge one.
