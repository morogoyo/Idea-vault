# Idea Vault Recovery Key Guide (outline)

> **Status: outline, Sprint 0.** Backup encryption and recovery are planned for Sprint 3A. No backup or recovery screens exist yet, so every button, screen and field name below is a placeholder marked **[UI label TBD]**. This guide will be checked against the `uat` build before release. It describes the locked design; it does not describe working software yet.

## Contents

1. [What the recovery key is](#1-what-the-recovery-key-is)
2. [Why it matters](#2-why-it-matters)
3. [When the key is created and shown](#3-when-the-key-is-created-and-shown)
4. [How to back it up safely](#4-how-to-back-it-up-safely)
5. [What not to do](#5-what-not-to-do)
6. [How to restore with the recovery key](#6-how-to-restore-with-the-recovery-key)
7. [If you forget your passphrase](#7-if-you-forget-your-passphrase)
8. [FAQ and troubleshooting](#8-faq-and-troubleshooting)

## 1. What the recovery key is

- Idea Vault can back up your ideas to a cloud storage target you choose: Google Drive, OneDrive, an S3-compatible bucket, Dropbox or a WebDAV server.
- When a cloud target is set up, **client-side backup encryption is on by default** (locked default D4). Your ideas are encrypted on the tablet before they are uploaded, so the storage provider cannot read them.
- The backup is protected by a **backup passphrase** that you choose. The app can also give you a **generated recovery key**, which is **shown once**.
- The passphrase and the recovery key are both "recovery secrets": either one can unlock an encrypted backup. Each protects a copy of the backup data key, and that protected copy is stored in the backup's manifest file (and optionally in a local export). This lets a new tablet open the backup without the old tablet.
- The recovery key is not your tablet PIN, your Google or cloud account password, or your optional app lock.

## 2. Why it matters

- Idea Vault is local-first. The keys that protect the data on your tablet are held in the Android Keystore, and **Keystore keys never leave the device and do not survive a reset or uninstall**.
- Android cloud backup and device-to-device transfer are turned off for Idea Vault's data, so a new tablet does not receive your ideas automatically.
- After the tablet is lost, reset, or the app is uninstalled, the way back is a **remote backup plus your passphrase or recovery key**.
- **If you lose both the passphrase and the recovery key, encrypted backups cannot be restored.** Nobody can recover them for you, because the app has no server that holds your keys.
- If that happens, the ideas stored on a tablet you still have, and any local export you made, are still available. A local export is the last-resort recovery.

## 3. When the key is created and shown

- Planned timing: when you turn on backup encryption while setting up a cloud backup target. Because encryption is on by default when a cloud target is configured, this is expected during backup setup. **[UI label TBD — Sprint 3A]**
- The generated recovery key is **shown once**. The exact screen, and whether the app asks you to confirm that you saved it, are **[UI label TBD — Sprint 3A]**.
- If you turn backup encryption off, there is no encrypted backup to recover, and the app warns that the storage provider can read your data.
- Whether the app can show or replace the recovery key later is not specified yet. **[TBD — confirm during Sprint 3A]**

## 4. How to back it up safely

The recovery key is shown once, with a clear warning. The suggestions below are general good practice for secrets and should be confirmed before the guide is finalised.

- Save the recovery key **as soon as it is shown**, before you close the screen.
- Keep it in **at least two separate safe places**, so one loss does not lock you out. For example:
  - a trusted password manager, stored as a secure note;
  - a printed or handwritten copy kept somewhere private and safe, such as a locked drawer or safe.
- Keep your **backup passphrase** safe too. It is also a recovery secret.
- Check now and then that you can still find the copy, and that it is readable.
- Keep the recovery key **separate from the tablet** if you can, so losing the tablet does not also lose the key.

## 5. What not to do

- **Do not** take a screenshot of the recovery key or save a photo of it to an unencrypted photo library or cloud folder.
- **Do not** store it in the same cloud folder or account that holds the Idea Vault backup, where someone who gets into that account could find both.
- **Do not** share it by email, text, chat or with anyone else.
- **Do not** paste it into source code, a git repository, an issue, a log, a support ticket or a document others can see.
- **Do not** close the "shown once" screen before you have saved the key. **[Behaviour TBD — Sprint 3A]**
- **Do not** rely on the tablet alone: the tablet's own keys are lost if the tablet is lost, reset or the app uninstalled.

## 6. How to restore with the recovery key

Outline only; exact steps and labels are pending Sprint 3A implementation.

1. Install Idea Vault on the new tablet or fresh install. **[UI label TBD]**
2. Choose to restore from a backup instead of starting empty. **[UI label TBD]**
3. Connect the backup target that holds your backup (Google Drive, OneDrive, S3-compatible, Dropbox or WebDAV). **[UI label TBD]**
4. When asked, enter your **backup passphrase** or your **recovery key**. **[UI label TBD]**
5. Wait for the restore to finish. The app rebuilds your ideas from the latest good snapshot, the later changes and the attachments.
6. Check that your ideas, recordings and handwriting are back.

If the passphrase or recovery key is wrong, or the backup has been tampered with, the restore is refused and nothing is partly imported.

## 7. If you forget your passphrase

- Use the **recovery key** instead, if you saved it.
- If you remember the passphrase, you can change it later; changing it re-protects one key and does not re-encrypt every backup file.
- If you have **neither** the passphrase nor the recovery key, the encrypted backups cannot be restored. Ideas on a tablet you still have, and any local export, remain available.

## 8. FAQ and troubleshooting

| Question | Answer |
|---|---|
| Do I have to use backup encryption? | No. It is on by default when a cloud target is set up, but you can turn it off. If you do, the app warns that the storage provider can read your data. |
| Is my recovery key stored in the cloud in readable form? | No. The passphrase or recovery key is never stored in plaintext or uploaded. The backup stores only a protected copy of the backup data key. |
| I lost my tablet. Can I get my ideas back? | Yes, if you have a remote backup and your passphrase or recovery key. Install Idea Vault on the new tablet and restore. |
| Can I move to a new tablet with Android's device transfer? | No. Idea Vault's data is excluded from Android cloud backup and device-to-device transfer. Use a remote backup and restore. |
| The restore says my passphrase is wrong. | Check for typing mistakes and try the recovery key. A wrong passphrase is refused with no partial import. |
| The restore says the backup was tampered with. | The app refuses to restore a backup whose manifest or files fail the integrity check, with no partial import. Try another backup target or snapshot if you have one. **[UI label TBD]** |
| Some recordings or handwriting are missing after restore. | An idea stays usable even if an attachment has not downloaded yet; the attachment is marked pending and retried. **[UI label TBD]** |
| The backup was made by a newer version of the app. | A newer backup format opens read-only and is not overwritten. Update the app first. |
| I use more than one backup target. Do I need a key for each? | Not specified yet. **[TBD — confirm during Sprint 3A]** |

---

*Sprint 0 outline for Idea Vault backup recovery. UI labels will be updated when Sprint 3A lands.*
