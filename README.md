# Idea Vault

Idea Vault V1 is a custom-built, tablet-first Android app for capturing ideas with as little friction as possible. It lives on the tablet home screen as a resizable widget, so you can capture a thought by voice, stylus or typing in a single tap, with no required title, folder or tag.

> **Status: Sprint 3A (sync core, client-side backup encryption, restore, S3 + WebDAV).** Locked defaults D1–D9 remain architecture constraints. Sprint 3A adds the append-only sync engine, encrypted backup format, restore, conflict copies, and S3-compatible plus WebDAV adapters. Drive, OneDrive and Dropbox OAuth adapters land in Sprint 3B. OCR and semantic search land in Sprint 4.

Repository: [`morogoyo/Idea-vault`](https://github.com/morogoyo/Idea-vault).

## Contents

- [Project overview and V1 scope](#project-overview-and-v1-scope)
- [Architecture overview](#architecture-overview)
- [Local-first encrypted storage](#local-first-encrypted-storage)
- [Backup, sync and recovery](#backup-sync-and-recovery)
- [Branch and release workflow](#branch-and-release-workflow)
- [Environments](#environments)
- [Development setup](#development-setup)
- [Documentation](#documentation)
- [Security rules for contributors](#security-rules-for-contributors)

## Project overview and V1 scope

Glance at the home-screen widget, tap the microphone, the pen or the text button, and speak, write or type the idea. The idea is saved immediately to the encrypted local store and works with no network. Later, the app can gently help organise ideas.

**V1 features (Android tablets first):**

1. **Instant capture in three modes:** voice (record plus automatic transcription), stylus/handwriting (ink canvas plus optional OCR) and quick typing. Single-tap entry from the widget and the app icon. No required metadata. Lock-screen / quick-settings entry is a stretch item only and is not part of the V1 Definition of Done (D9).
2. **Resizable home-screen widget**, from quarter-screen to full-screen. It launches a lightweight capture screen per mode and shows recent ideas and soft prompts at larger sizes. Capture itself happens in a normal Activity with a translucent, dialog-like theme over the home screen; the widget cannot host an ink canvas, a text field or live recording.
3. **Soft follow-up prompts:** optional, deferred, dismissible and snoozable enrichment, with a global setting to turn prompts off.
4. **Project awareness:** a user-configurable project list (seeded with Work, Personal and Side Projects) with one-tap accept/dismiss suggestions. Project names are plain labels inside Idea Vault.
5. **Duplicate detection:** background semantic matching with a "You've had this idea before" card offering Merge, Link / build on, or Keep both.
6. **Search:** full-text plus semantic search across typed notes, voice transcripts and handwriting OCR text, filterable by project and date.
7. **Local-first encrypted storage and pluggable background backup/sync:** Google Drive, OneDrive, S3-compatible buckets, Dropbox and WebDAV (self-hosted), with conflict copies and client-side backup encryption that is on by default when a cloud target is configured (D4).

**Locked defaults D1–D9:**

| # | Decision | Locked default |
|---|---|---|
| D1 | Stack | Native Kotlin + Jetpack Compose + Glance, with a pure-Kotlin `:core` module checked in CI |
| D2 | V1 sync scope | Backup + restore verified on one tablet; format designed for multi-device; multi-device conflicts tested by simulation |
| D3 | Multiple backup targets at once | Allowed; each target is an independent replica, changes merge locally and fan out |
| D4 | Client-side backup encryption | On by default when a cloud target is configured, with a recovery key shown once; can be turned off, and the UI then warns that the provider can read the data |
| D5 | Adapter order | S3-compatible and WebDAV first, then Drive, OneDrive and Dropbox after OAuth registrations; all five stay V1 scope |
| D6 | Widget on a locked device | Capture buttons only; recent ideas shown only when unlocked |
| D7 | Voice capture from the widget while locked | Require unlock first |
| D8 | Audio retention | Keep locally until deleted |
| D9 | Lock-screen / quick-settings capture entry | Stretch only, not in the V1 DoD |

**Non-goals for V1:** iPadOS/iOS build (planned V2 follow-on; V1 only keeps the architecture portable); extending an existing notes app; multi-user, sharing or collaboration; forced folders, required titles or tags; runtime integration with any other product; a hosted Idea Vault server or custom sync backend; phone-first, wearable or desktop apps; real-time collaboration, rich documents, tasks, calendars or interrupting reminders; public Google Play publishing; lock-screen widgets and quick-settings tiles; draw-over-other-apps windows; third-party analytics or crash SDKs unless approved.

Idea Vault is a **standalone** project in `morogoyo/Idea-vault`. It has no runtime dependency on any other application repository, database or deploy pipeline. CI runs on GitHub Actions in this repository.

## Architecture overview

**Stack (ADR-IV-01, D1):** native Android with Kotlin, Jetpack Compose for the UI and Jetpack Glance for the home-screen widget.

**Modules:**

- **`:core`** — platform-neutral, pure-Kotlin/JVM module holding domain models, storage schema contracts, backup format contracts, conflict rules, capture policies and AI provider interfaces. It must not import `android.*` or `androidx.*`. The Gradle task `verifyCorePureKotlin` and CI fail the build if it does (REQ-IV-36). In V2, `:core` can be converted to a Kotlin Multiplatform `commonMain` module.
- **`:sync-contracts`** — pure-Kotlin/JVM adapter contract shared by S3-compatible, WebDAV, Drive, OneDrive and Dropbox implementations.
- **`:widget`** — Glance `GlanceAppWidget` with `SizeMode.Responsive` Compact / Medium / Large buckets and a locked capture-only state.
- **`:app`** — Compose shell, translucent capture Activity, AndroidX Ink canvas, unlock-gated voice foreground service.

**Key design decisions:**

| Area | Decision |
|---|---|
| Widget and capture (ADR-IV-02) | Glance with `SizeMode.Responsive`; each widget button launches a lightweight capture Activity with a translucent theme through a `PendingIntent`. No `SYSTEM_ALERT_WINDOW`. Recording starts only in the foreground capture Activity, never from background work. Target: widget tap to input-ready screen p90 < 1 s cold and warm for text and stylus; voice p90 < 1.5 s cold. No AI model load before the first input frame. |
| Local storage (ADR-IV-03) | SQLCipher-encrypted SQLite; encrypted files for audio and ink; FTS5 full-text search; `PRAGMA user_version` migrations with a pre-migration `VACUUM INTO` snapshot. |
| Backup and sync (ADR-IV-04) | Cloud targets act as backup and multi-device sync stores using an append-only per-device change log, periodic snapshots and content-addressed blobs. The live database is never synced. |
| Conflicts (ADR-IV-05) | Concurrent edits are both kept; the losing version becomes a conflict copy shown in a "Conflicts" view. Ordering is clock-independent (higher revision wins, ties broken by device ID). Deletes use tombstones. |
| AI (ADR-IV-06) | On-device first behind `SpeechToTextProvider`, `HandwritingOcrProvider`, `EmbeddingProvider` and `ProjectSuggestionProvider`, each with an optional cloud implementation (user-supplied key in Keystore, per-capability consent, off by default) and an offline fallback. |
| Duplicates and semantic search (ADR-IV-07) | One embedding per idea from typed text + transcript + OCR text; cosine similarity with a configurable threshold; semantic ranking blended with FTS5. |
| Backup encryption and recovery (ADR-IV-08) | Client-side encryption on by default (D4); Argon2id-derived master key wraps a random backup data key; authenticated manifest. See [RECOVERY-KEY-GUIDE.md](RECOVERY-KEY-GUIDE.md). |
| Background work (ADR-IV-10) | WorkManager for transcription/OCR retries, embeddings, duplicate checks and cloud sync. WorkManager never starts microphone recording. |
| Data safety and rollback (ADR-IV-11) | Local snapshots before migrations and restore; append-only sync with conflict copies; local export as last-resort recovery. |
| Distribution (ADR-IV-12) | dev/UAT builds are debug or internal-signed APKs installed by sideload; personal release is a signed release APK or Play Internal Testing. |

**Offline / local-first:** every capture saves to the local encrypted store first and succeeds with no network (REQ-IV-22). Saved captures survive app kill and reboot; a capture in progress is saved incrementally as a draft (REQ-IV-23). Transcription, OCR, embeddings and sync run afterwards or in the background, and the foreground capture never waits on them.

## Local-first encrypted storage

- All ideas, ink, audio, transcripts, embeddings, projects and settings are stored locally in an encrypted SQLite database (SQLCipher), plus encrypted files for audio and ink under app-private storage (REQ-IV-22, ADR-IV-03).
- The random database key is generated on first run and wrapped by an Android Keystore AES-256-GCM key used directly (no `EncryptedSharedPreferences`). StrongBox is used when available, otherwise the TEE. The wrapping key does **not** require user authentication, so background sync, transcription and widget updates work while the device is locked (A14). The optional app lock (biometric / device credential) is a UI gate, not a key gate (REQ-IV-33).
- Audio and ink files use per-file keys wrapped by Keystore. Ink is stored as vector strokes plus a rendered image.
- Android cloud backup and device-to-device transfer are excluded: `android:allowBackup="false"` plus data-extraction rules keep the database, attachments, wrapped keys and secret stores out of them (REQ-IV-44). Moving to a new tablet therefore uses a remote backup plus the passphrase or recovery key.
- OAuth tokens, S3 access keys, WebDAV credentials and optional AI API keys are stored only with Android Keystore protection: never in plaintext files, logs, crash reports, app-data backups or git (REQ-IV-29).
- Local snapshots are taken before each migration and before restore. Local snapshots are lost with the tablet, so remote backups plus the recovery secret are the recovery path after device loss.

## Backup, sync and recovery

- **Targets:** Google Drive, OneDrive, S3-compatible buckets, Dropbox and WebDAV. Each can be enabled individually, and several may be enabled at once (D3). S3-compatible and WebDAV come first; Drive, OneDrive and Dropbox follow once OAuth app registrations exist (D5). All external services are optional.
- **Format (conceptual):** an app-specific folder on each target holds `manifest.json` (format version, encryption flag, Argon2id parameters and salt, recovery-wrapped backup data key, device list; authenticated), `snapshots/`, per-device `changes/<device>/<seq>.change` files and content-addressed `blobs/<sha256>`. Objects are immutable once written.
- **Boundaries:** the live SQLite/SQLCipher file and its `-wal` / `-shm` files are never uploaded or downloaded. Blobs upload before the change that references them. Sync runs in the background with WorkManager when a target is configured and the network allows; a manual "Back up now" is available (REQ-IV-25).
- **Encryption (D4):** on by default when a cloud target is configured. When turned off, the UI warns that the storage provider can read the data, and the manifest records the unencrypted state.
- **Network:** HTTPS only; plain HTTP endpoints are refused. A self-signed WebDAV certificate is accepted only through an explicit trust step that pins its fingerprint (REQ-IV-45).
- **Restore:** the vault can be restored from any configured target onto a fresh install or a new tablet using the backup passphrase or the recovery key (REQ-IV-28, REQ-IV-43). A local export of all ideas is available independent of any cloud target (REQ-IV-34).

See **[RECOVERY-KEY-GUIDE.md](RECOVERY-KEY-GUIDE.md)** for how to back up and use the recovery key.

## Branch and release workflow

Branch flow: `feature/*` → `dev` → `uat` → `master`.

1. Implementation happens only on `feature/*` branches, with pull requests into `dev`.
2. Code review merges clean PRs into `dev` and `uat`.
3. Every `master` merge needs explicit approval at the exact head SHA.
4. Signed release builds, Play Console distribution and any paid service need a go-ahead.
5. CI runs on GitHub Actions for every PR: build, lint, unit tests, secret scan and the `:core` Android-import purity check. CI must be green before review.

Rollback: revert the feature merge on `dev`/`uat` through a revert PR. On the device, reinstall the previous APK and, if the schema changed, restore the pre-upgrade local snapshot or a backup.

## Environments

| Environment | What | Gate |
|---|---|---|
| CI | GitHub Actions on every PR | Green CI before review |
| dev | `feature/*` PRs merged into `dev`; debug/internal APK; Android tablet emulator | Review |
| uat | `dev` → `uat` promotion; internal APK sideloaded on the physical Android tablet | Review; tablet access |
| personal release | `uat` → `master`; signed release APK or Play Internal Testing | Exact-SHA approval; signing/distribution go-ahead |

## Development setup

**Prerequisites**

- JDK 17
- Android SDK with `platforms;android-35` and `build-tools;35.0.0`
- `ANDROID_HOME` (or `local.properties` with `sdk.dir`) pointing at the SDK

**Commands**

```bash
./gradlew verifyCorePureKotlin
./gradlew test
./gradlew assembleDebug
./gradlew lintDebug
./gradlew hygieneCheck
./scripts/verify-manifest-constraints.sh
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

Install on a connected tablet or emulator:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Sprint 0 spike notes, including which checks CI can prove and which tablet measurements are still pending, are in [docs/spikes/sprint0-results.md](docs/spikes/sprint0-results.md).

## Documentation

| Document | Purpose | Status |
|---|---|---|
| [RECOVERY-KEY-GUIDE.md](RECOVERY-KEY-GUIDE.md) | End-user guide for backing up and using the backup recovery key | Outline (Sprint 0); exact UI labels pending Sprint 3A |
| [docs/spikes/sprint0-results.md](docs/spikes/sprint0-results.md) | Sprint 0 CI results and pending tablet measurements | Sprint 0 |
| Cloud-target setup guide | OAuth apps, S3 and WebDAV setup, secret names only | Planned (Sprint 4) |
| End-user guide | Capture, widget, prompts, projects, duplicates, search, backup/restore, encryption and recovery key | Planned (Sprint 4) |

## Security rules for contributors

- Never commit secrets, tokens, keys, passphrases, recovery keys or signing keys. Signing keys are stored outside git.
- No idea content, transcripts, OCR text, tokens, keys or passphrases in logs, crash reports or analytics (REQ-IV-46).
- Never sync or upload the live database file.
- Implementation stays on `feature/*` branches with PRs into `dev`; never push directly to `dev`, `uat` or `master`, and never force-push shared history.
