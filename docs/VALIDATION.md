# Candidate verification

## First hardware report and retest

| Board and firmware | Observed on the original 1.0.4 debug APK | Expected on debug fix1 |
| --- | --- | --- |
| Cardputer-ADV reporting `M5Stack Cardputer`, 1.17 | Navigation replies continued. Android counted 31 image records and 26 rejected screen packets. The last rejection was an unresolved image or profile. The report did not include the failing path. | With a bundled theme, connect and move from WiFi to BLE and back. Compare the scenes and selected labels with the board. Open a submenu, return, unplug and verify the header changes to USB disconnected. |
| LILYGO reporting `Lilygo T-Embed CC1101`, 1603cf3 | Firmware boot output arrived during capture start, before the first geometry record. The report contained no decoded panic backtrace. | Connect with the same firmware. Verify the board stays up, the header follows it and NEXT changes the selected option. The report should show firmware menu results and zero native capture packets. |

Both fix1 rows require a physical retest. In Bruce 1.17 the asynchronous image sender resolves a queued slot against a single shared path buffer that a screen clear can erase. Both inspected firmware revisions also start the queue and worker without checking every allocation. The supplied reports do not establish which firmware instruction caused either symptom.

[Firmware 1.17 logger](https://github.com/BruceDevices/firmware/blob/2b6ba4d490bfcf94ce2574c6154537dbd5838c3d/src/core/tftLogger/tftLogger.cpp) · [T-Embed build logger](https://github.com/BruceDevices/firmware/blob/1603cf3c6d3472dfe4bf5af7f0dd2abdf82bcac7/src/core/tftLogger/tftLogger.cpp)

## Reproducible software checks

| Check | Evidence and boundary |
| --- | --- |
| Reference APK | apksigner verified v2/v3. Rebuilt 1.0.3 from its separate source bundle and compared all 26 unsigned APK entries to the submission, including classes.dex and AndroidManifest.xml. All matched. |
| Candidate builds | API 35, min 26. Debug and unsigned release assemble. Both Android Lint reports show no issues. |
| USB, displays, content and filesystem failures | 24 host test programs, including a replay of both field-reported identities and rejection of native capture on the affected T-Embed build. The new cases exercise max/min notes, mixed EOL, disallowed names, changed originals, backup collision, rename failure, staging corruption, reinstall and image record validation. The 22 existing host programs retain the Light USB/parser and renderer checks. |
| Upstream content | All 18 arcade SHA-256 checks, both Pocket Buffer storage tests and the upstream validator for all 22 themed folders passed. |
| APK against upstream | 41 catalog entries, 404 install files and three original MIT notices compared byte for byte. Includes 19 .bjs, 22 manifests, 352 menu images and 11 Plus previews. The independent verifier also checks for extra APK companion entries. |
| Android 8.0 runtime | Installed the debug and instrumentation APKs in an API 26 x86_64 emulator. Android decoded all 352 menu assets at the expected size, rejected the opposite board profile and loaded 41 entries. A regression covers the ten canonical paths clipped to 52 bytes on non-PSRAM builds and rejects a changed parent. Physical board behavior is tracked separately below. |

The API 26 picker granted its real external storage provider access to the top-level BruceJS folder on emulated storage. From the installed app, the Pocket Buffer install returned **Installed and verified**. An independent read of `/sdcard/BruceJS/Utilities/nano.bjs` produced SHA-256 `fcb6c907fcaccb9e3781da100a075ee4b76401381055ff98e1eb717b88862ef0`, identical to the published bytecode. Physical SD and OTG checks remain below.

## Acceptance checklist

Test each row on the listed device(s). Record the **APK hash, Android model/API, OTG reader, board marking, firmware version/build options, card filesystem and observed outcome**. Use a disposable test note and a backed-up card for recovery exercises.

- [ ] **All three boards, existing behavior.** Install a production-signed candidate over signed Light. Confirm the saved device name, private legacy notes and scaling survive. Check connect/cancel/deny, multiple USB devices, navigation-only, start/stop native capture, dial, SELECT, EXIT and a cable removal mid-command. Confirm reconnect does not replay the command. Check an actual main-menu return before capture recovery.
- [ ] **Cardputer-ADV, notes.** Install nano.bjs and open via Files → JS Script Run. Write a note using G0 → O. Read it on Android, edit it and reopen it on the board with G0 → R. Compare tabs, trailing newline and bytes for both LF and CRLF. Test an empty file and the 512 logical/631 physical-byte CRLF limit. Attempt a 161-character line, a 121st line, mixed EOL and non-ASCII. Confirm the last valid bytes survive each rejection.
- [ ] **Cardputer-ADV, conflicts.** Change the original from a second editor before pressing Save. Try a case-only filename collision and an existing .tmp or .bak. Android must stop and retain both versions. Rename the draft to an unused name to save a separate copy.
- [ ] **Arcade on ADV, standard CC1101 and Plus.** Launch each of the nine titles from the corresponding folder. Release the launch button and start with the game's title-screen control. Test sustained input, steering, simultaneous movement/fire where applicable, pause, exit and a second launch. Exercise Float Routing undo/restart and Core Packing rotate/drop. Compare the in-app control hint to actual buttons. Do not substitute remote navigation pulses for held GPIO or keyboard state.
- [ ] **Themes on ADV and Plus.** Install each numbered theme and select its manifest in Config. Visit each of the 16 entries the firmware build exposes. Check native colors, LED where fitted, centering, nrf/wire filename exceptions and restoration of Default. Compare the actual board to the mirror on both image formats. Mark uncompiled menu entries separately.
- [ ] **Card installer and catalog.** Make one clean install and one matching repeat. Introduce a wrong image or .bjs at the destination. The app must report the conflict and preserve the changed bytes. Repeat with a missing menu asset, wrong folder, read-only provider, low space and reader removal during staging. Inspect .part before retrying, then clean it up manually after identifying its contents.
- [ ] **Interruption and lifecycle.** Cancel the Android picker, leave/return to the app, rotate during note editing and simulate provider permission loss. Stop capture before entering the card tools. No board command or second card write should be replayed. On a slow provider expect a waiting message, then cancellation where supported. Reopen and verify the actual files after an ambiguous rename.
- [ ] **Firmware differences.** Try an unrecognized board and an interpreter-disabled build. Confirm the remote and file installer report their own outcomes independently. A copied .bjs alone does not establish that this firmware can run it. Generic Cardputer output requires a physical model check. The standard T-Embed profile should offer Arcade only.

## Open validation

The two theme editions and the three Arcade hardware targets are established by upstream files. Exact-candidate physical acceptance, sustained input/timing, hardware LED behavior, and a production-signed upgrade remain open. There is no upstream T-Embed Pocket Buffer build, no standard T-Embed theme edition, and no published interface for unsaved buffer or game state replication. A different firmware version or third-party document provider requires its own acceptance run.
