# Companion content

## Board selection and data flow

Android reads the model-independent USB identity for navigation. The user selects the physical model separately when preparing a card. This works with the board disconnected and avoids inferring an ADV from the generic Cardputer banner. The Android catalog is generated from Git objects at the three revisions recorded in the [audit](COMPATIBILITY_AUDIT.md). No download occurs on the phone. Changes to an upstream default branch do not alter an installed catalog.

| Content | Android selection | Final card path | Activation |
| --- | --- | --- | --- |
| Pocket Buffer | Cardputer-ADV → Install Pocket Buffer | `/BruceJS/Utilities/nano.bjs` | Files → SD Card → file → JS Script Run |
| Arcade | Select a board → Arcade games | `/BruceJS/Games/<slug>-adv.bjs` or `<slug>-cc1101.bjs` in the same folder | Files → SD Card → file → JS Script Run |
| ADV theme | Cardputer-ADV → Firmware themes | `/Themes/ADV/<number_name>/theme.json` with sibling `menu/` | Config → UI Theme → SD Card |
| Plus theme | T-Embed CC1101 Plus → Firmware themes | `/Themes/T-Embed/<number_name>/theme.json` with `menu/` and `preview.png` | Same firmware theme picker |
| Saved Pocket Buffer document | Cardputer-ADV → Pocket Buffer notes | `/Notes/<filename>` | Open in either editor after saving and ejecting the card |

Grant the system picker access to the named top-level folder. It may be necessary to create the folder first. On Android 11 and later, the system can restrict volume-root selection. A reader/provider must support create, open for write, read, rename and, for note replacement, delete. Android's external storage provider exposes enough information to reject a nested lookalike. For providers with opaque IDs, confirm the volume and parent in the picker. Selecting a folder on phone storage writes there. USB serial mode does not expose the Bruce SD as an Android file system.

## Pocket Buffer

Save and exit on the device before moving its card. Wait for the phone's verified-save message before ejecting the card and reopening the file in Bruce. The transfer unit is one saved document. Cursor, live buffer, dirty flag, search term, keyboard state and one-line clipboard belong to the running firmware script.

Android accepts printable ASCII, tab and uniform LF or CRLF. The maximum is 512 logical bytes, 120 lines including a trailing empty line, and 160 characters on any one line. With 119 CRLFs a valid file can occupy 631 bytes on disk. Tabs count as one stored character. New notes use LF. Opening a CRLF note preserves CRLF and its trailing newline on save. When a file has no newline its previous convention cannot be inferred, so newly added lines use LF. The editor's prompt/search limit is 90 ASCII characters. Android includes the seven bytes of `/Notes/` when checking a name. The upstream editor additionally accepts absolute paths in other existing directories. The phone editor scopes access to the selected Notes folder. The phone's older saved session JSON remains under **Settings → Saved notes** and uses its original exporter.

After a read, Android retains the original bytes while editing. A save checks the original again, writes a sibling `.tmp`, reads it back, moves the old file to `.bak`, publishes the new file, verifies it and removes the matching backup. An edited or missing original, case collision, existing recovery file, non-ASCII text or invalid path stops the operation. A different unused filename saves a copy. Close note asks before discarding edits. Android process death during a write can leave recovery files. Inspect their contents and the final name before choosing a version to retain. A document provider offers no distributed lock or cross-device change-feed. Use one writer at a time.

## Arcade

Each of the nine titles has a standalone 32-bit MicroQuickJS bytecode build for each control profile. The file contains the complete game. Download metadata, ROMs, external asset lookup and saved-state interchange are absent in the audited distribution. The catalog derives the title from the actual release slug and the per-title instructions from the upstream controls table. The source folders and artwork are development inputs. Keep the installed filename intact so the two editions can share a card.

On ADV use the physical keyboard and G0. On T-Embed use the wheel, click/hold and the separate Back button. Follow each title's exit prompt. Bruce's generic serial navigation covers menu selection. The games can poll physical GPIO while a button is held, and the editor reads key words and modifiers. No equivalent remote chord/keyboard interface is specified by these projects. The content UI does not execute an Android copy of the game. With USB attached, the existing Remote controls can navigate Bruce Files to launch it. The firmware owns execution, audio, score, pause and exit. The interpreter's lifecycle banner has no game identifier. A quiet serial stream does not prove that a game has finished.

## Themes

The 16 manifest keys are `wifi ble rf nrf lora fm ir ethernet gps rfid files interpreter clock others wire config`. All paths are relative to the manifest. ADV uses baseline 240 × 105 JPEG images on a 240 × 135 panel. Plus uses indexed 320 × 140 PNG on 320 × 170, with a full-height preview. Its filenames include `menu/nrf24.png` and `menu/wire_tools.png`. The ADV equivalents are `menu/nrf.jpg` and `menu/wire.jpg`. The three UI colors are hexadecimal RGB565. `ledColor` has six hex digits. The Plus manifests request brightness 25 and effect 0. All ship with border and label disabled. No font binaries or font mapping are supplied. Bruce can create its own PNG cache on the device.

The installer groups the editions under different parents and publishes a theme directory after read-back of the complete package. Reinstalling verifies expected files and preserves any unrelated files, including firmware caches. Changed or incomplete packages stop with a conflict. To replace a customized theme, move the existing folder aside on the card first. The firmware also supports manually installed themes in LittleFS. Android's installer writes to the selected card folder. Apply the theme through Bruce or choose **Config → UI Theme → Default** to restore its built-in look.

**Firmware menu view.** The phone reads `settings themeFile` and the firmware's `optionsJSON` reply. When the active path ends in `theme.json` and passes validation, the app requests the firmware's MD5 of that small text file to identify a bundled manifest, including copies in renamed folders. This is a content lookup. If the firmware supplies no digest, the app can match a known folder and panel size. An unfamiliar digest or wrong panel falls back to labels. Image filenames come from the packaged manifest for the selected firmware label, including the NRF24 and Wire Tools exceptions. USB does not transfer the image pixels. Edits to individual card images can therefore differ from the preview. A menu snapshot can stay on the last menu while a tool runs. Use the board screen for tools and SELECT.

**Native display mode.** A DRAWIMAGE record identifies an image by path, coordinates, centering flag and filesystem. The Android mirror looks up only the packaged image, keyed by the reported panel geometry, numbered theme folder and menu filename. On firmware with 64-byte records, ten long catalog paths are recognized by their unique truncated forms under the documented install folders. Unknown paths, wrong profiles and invalid images mark the mirror incomplete. A matching name supplies reference artwork and cannot authenticate the board's copy. Android never follows a wire path into an arbitrary document or initiates an asset download.

## Interrupted operations

The app stages installations under a sibling name ending in `.part`. An existing matching item is reported as already installed. A mismatch is left in place. Inspect a staging item after disconnect or provider failure before removing it or retrying. An app-side read-back verifies bytes through the provider. Eject the card normally so its hardware can flush writes.

Android permits one card transaction at a time. The page reports slow I/O after 12 seconds. At 45 seconds it cancels supported provider operations, closes its open descriptor and refuses additional steps. A provider may ignore cancellation of a call already in progress, particularly rename. Wait for completion or reconnect and inspect the actual names. There is no automatic replay of an ambiguous write. A card permission grant is scoped to the selected folder and activity/task. The phone needs no broad filesystem or Internet permission.

[Android document storage](https://developer.android.com/training/data-storage/shared/documents-files) · [Bruce 1.17 theme loader](https://github.com/BruceDevices/firmware/blob/2b6ba4d490bfcf94ce2574c6154537dbd5838c3d/src/core/theme.cpp)
