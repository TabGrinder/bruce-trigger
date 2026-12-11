# Compatibility audit

## Inputs and provenance

| Input | Exact revision or fingerprint | Evidence used |
| --- | --- | --- |
| Attached Bruce Trigger APK | SHA-256 `8486fa75c2503598824d91181d2b879df1085921c6ad6200c8fc905b858aebfa` | 378,601 bytes. Binary manifest, DEX, resource table, ZIP listing and APK signing block. |
| [Bruce Trigger public main](https://github.com/TabGrinder/bruce-trigger/tree/f07e898649026b58d8dcd551372136ef7b66b5c3) | `f07e898649026b58d8dcd551372136ef7b66b5c3` | Gradle 1.0.2/102 app metadata, README, scripts, USB, renderer and test tree. No public v1.0.3 tag found at inspection. |
| Recovered 1.0.3 Light source bundle | `f17befe8887ffedb0141aafd8b8e2d7c67375f40` | Direct child of the public main above. All 26 unsigned release entries rebuilt from this source agree byte for byte with the signed input. |
| [Pocket Buffer](https://github.com/TabGrinder/pocket-buffer/tree/ebd5a7efaa80d8aa1c2ac2b9f96d42baf20927ef) | `ebd5a7efaa80d8aa1c2ac2b9f96d42baf20927ef` | app/nano.bjs, src/editor.js, test/files.cjs, docs/BUILD.md, README and license. |
| [TabGrinder Arcade](https://github.com/TabGrinder/bruce-arcade/tree/15f14dd0dcab3301de92b70ff9ef201ac87d72d6) | `15f14dd0dcab3301de92b70ff9ef201ac87d72d6` | 18 release files and SHA256SUMS, device-specific JS sources, build scripts and controls.md. |
| [Firmware Themes](https://github.com/TabGrinder/bruce-firmware-themes/tree/7c53bd546660dae3e479dbf7bcd710730929061c) | `7c53bd546660dae3e479dbf7bcd710730929061c` | Both install trees, manifests, independent upstream image validator, artwork/preview distinction and license. |
| [Bruce firmware 1.17](https://github.com/BruceDevices/firmware/tree/2b6ba4d490bfcf94ce2574c6154537dbd5838c3d) | `2b6ba4d490bfcf94ce2574c6154537dbd5838c3d` | File menu, interpreter_commands.cpp, keyboard_js.cpp, gpio_js.cpp, theme.cpp, display.cpp and tftLogger.cpp. Source inspection provides protocol evidence. |

## APK inventory

Package `com.tabgrinder.brucetrigger`, version 1.0.3/103, minimum API 26, target/compile 35. APK Signature Scheme v2 and v3 verified. The RSA-3072 signer certificate SHA-256 is `041ca9035b9e807025a0b12c3f01229800448267d1f17a46ec517cdf4514440b`. The ZIP contains 29 entries, one DEX (142 class definitions), the binary manifest and resource table, launcher WebPs and XML, app/backup XML, license assets, raw font/display notice, Gradle metadata and three JAR signing metadata entries. DEX SHA-256 is `5807709618863a0f26d02fe2afd08afe346824d3487791150a27f753fd27d549`. No native .so, theme pack or game binary is present.

The only manifest component is exported singleTask MainActivity with MAIN/LAUNCHER. USB host is optional for installation. No uses-permission entries, content provider, background service, deep link or external content intent filter appear. Backup and cleartext traffic are disabled. The app registers a per-request USB permission broadcast at runtime using its package and a UUID with an immutable PendingIntent. The existing note exporter sends ACTION_CREATE_DOCUMENT for application/json. These outgoing actions are distinct from launch intents accepted by the APK.

Archived baseline views show the USB remote and the settings available before the companion catalog was added. [Light remote](images/remote.png) · [Light settings](images/settings.png)

## Observable behavior and wire contracts

| Path | What the implementation verifies | Limits and failure behavior |
| --- | --- | --- |
| Identification | User selects a native Espressif CDC ACM control/data pair, data interface has one bulk IN and OUT. VID 303A. Supported PIDs 1001, 0002, 4000–4007. A terminated `info` response must contain a supported board and firmware identity. | USB descriptors and self-reported identity do not authenticate the hardware revision. The app handles ambiguous or detached interfaces and denies unsupported transports. |
| Navigation and diagnostics | Fixed newline-terminated ASCII controls. `nav prev/next/select/esc/up/down/prevpage/nextpage`, info, free, storage free and explicitly confirmed power actions. Existing CLI menu query is `optionsJSON`. | One outstanding command. Firmware response and prompt are distinct from a successful host write. Short writes, malformed input and timeouts block further work without replay. |
| Capture | Start/stop goes through a fixed RAM-only serial capability probe and display script. Startup uses `js run_from_buffer <length>`, firmware's input prompt, an EOF terminator, nonce marker, interpreter exit and CLI prompt. | Recent root-menu proof is required for orphan cleanup. Unconfirmed exit requires checking/restarting the board. A previous logger can outlive a foreground session. |
| Screen | Native binary frame starts with 0xAA, total length and opcode. Integers are big-endian. 99 carries geometry, 0 fills the screen. 1–17 and 20–21 cover supported geometry/text operations. 18 carries an external image reference. | Native records limited to 128 bytes, dimensions at most 1024 per side and 1,048,576 pixels. A partial frame expires after 2 s. Text-line buffer 2048 bytes. No transmitted sequence, CRC, framebuffer-complete flag, font file or heartbeat. Light rejected image records at rendering. |
| Local notes and preferences | Existing private session JSON in files/sessions with UUID-shaped names, including recoverable AtomicFile backups. Saved board label, scaling mode and recovery hints are app-private. | Per-record JSON limit 150,000 bytes. Old records keep their JSON exporter. Pocket Buffer documents use an independent ASCII format. |

## Differences and design decisions

Public 1.0.2 shipped a source-text JS bridge, a bundled Megalodon adaptation, sprite helpers and on-demand custom-theme transfers. Its documented primary profile was T-Embed. Light added Cardputer identity/geometry handling, bounded USB recovery and revised mirror scaling, and removed those optional systems. Reinstating the older text wrapper would not execute the published 32-bit binary .bjs payloads. The production solution uses each upstream's native file contract.

| Boundary | Implemented change | Owning code |
| --- | --- | --- |
| Build inputs | Read exact Git trees, check all 18 arcade digests, bytecode headers, manifest keys, color shapes and device image headers. Package the actual install files, controls and notices. | tools/prepare_content.py, app/build.gradle |
| Discovery | An offline index has 41 board-specific entries. Choosing a device filters the editor, executable edition and theme family. Detection on a mounted card compares package bytes when installing again. | CompanionCatalog, CompanionActivity |
| Card operations | One folder grant, opaque document IDs, bounded reads, case collision checks, read-back, staged publication and explicit recovery. USB parser receives no file paths. | AndroidCardTree, CardFiles |
| Note interoperability | Save visible ASCII, tabs and original newline convention within the firmware's byte and line limits. Compare against the opened revision on replacement. | PocketDocument, CardFiles |
| Theme mirror | Decode a bounded, recognized DRAWIMAGE path, choose the matching panel edition, read only APK assets and keep a 1 MiB bitmap cache. Centering adds half the difference between panel and image at the transmitted x/y. | ThemeRecord, CatalogArtwork, MirrorView |
| Launch and controls | From Bruce Files, select the installed file and JS Script Run. Existing Android remote navigation can select that menu action. Gameplay, keyboard chords, typing and audio use native board inputs. | Bruce 1.17 file menu and JS runtime, upstream per-title controls |
| Compatibility and lifecycle | Same production application ID, increased versionCode 104, debug app ID has .debug suffix. No manifest permission added. The new activity is internal. Existing USB state machine and private legacy JSON remain in place. | AndroidManifest, Gradle, MainActivity |

## Interfaces not present in the inputs

The three content repositories do not define an Android IPC service, HTTP endpoint, discovery handshake, live-buffer sync format or save-state exchange. There is no common game manifest or remote HID protocol. The launcher identifies the two game editions from the published paths and hashes. Firmware's CLI accepts `js run_from_file` and falls back from SD to LittleFS. Its handler returns success after dispatch even if the file loader fails. This candidate uses the upstream Files launch with the storage explicitly selected. A CLI prompt cannot prove that a particular title started.

Native capture and the firmware menu view use different evidence. The field report, alternative rendering path and required retest are recorded in the [validation matrix](VALIDATION.md).

The firmware image record includes x/y, centering, duration, filesystem (0 SD or 2 LittleFS) and a path starting at byte 12. It contains no artwork digest or pixel content. In 1.17, non-PSRAM builds cap records at 64 bytes, leaving 52 path bytes. Ten canonical install paths exceed that limit. The mirror accepts their unique precomputed 52-byte signatures only at that exact record length. An unknown parent or ambiguous signature falls back to an incomplete mirror. A path outside the indexed collection or an incomplete record leaves the mirror approximate. The manifests contain no custom fonts or per-game visual skins. Android does not claim an edition of Pocket Buffer for T-Embed or a theme collection published for the standard CC1101. Firmware build options can omit interpreter, menu entries, image support or LEDs. Physical validation and production-signing status are tracked in the [validation matrix](VALIDATION.md).
