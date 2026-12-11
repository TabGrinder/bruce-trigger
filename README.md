# Bruce Trigger

**1.0.4 Companion Edition · release candidate**

Control Bruce menus from an Android phone over USB, prepare a microSD for a specific board, and edit Pocket Buffer notes on the card. The remote keeps the rotary controls and display scaling of 1.0.3 Light. The companion catalog works offline on Android.

| Board | Pocket Buffer | TabGrinder Arcade | Firmware themes |
| --- | --- | --- | --- |
| M5Stack Cardputer-ADV | Editor and ASCII notes | 9 keyboard editions | 11 JPEG themes |
| LILYGO T-Embed CC1101 | No upstream edition | 9 wheel editions | No upstream collection for the standard board |
| LILYGO T-Embed CC1101 Plus | No upstream edition | Same 9 wheel editions | 11 indexed PNG themes |

## Prepare a card

1. Open **Settings → Companion content** and choose the model printed on the board.
2. Insert the card into a reader attached to Android. Choose an editor, game or theme and tap **Install on card**. Open the card's top-level `BruceJS` or `Themes` folder in the Android picker. Create it there if necessary.
3. Wait for **Installed and verified**, eject the card and return it to Bruce. For games and Pocket Buffer, open **Files → SD Card**, select the installed file and choose **JS Script Run**. For themes, open **Config → UI Theme → SD Card** and select its `theme.json`.
4. Use the board keyboard or wheel during play. Each game lists its own controls in the catalog. To edit a saved note on Android, select **Cardputer-ADV → Pocket Buffer notes** and grant access to the card's `Notes` folder.

## Use the USB remote

Connect an Android 8.0+ USB-host phone to Bruce using a data cable. Tap **CONNECT**, grant access to the selected USB device and return Bruce to its main menu. Choose **Navigation only** or **Start mirror**. Use PREV, NEXT, SELECT and EXIT or turn the dial. Auto, Crisp, Smooth and the expanded view are in **Settings → Mirror display**.

The mirror reconstructs native drawing commands. It can match a published theme's menu image by panel size and path. Modified artwork that retains a catalog path can differ from what the phone shows. The physical display and controls remain authoritative during games and text entry. Opening the card tools leaves the foreground remote. Stop capture from the main menu first if you want Bruce to acknowledge the stop.

| For | Read |
| --- | --- |
| File layout, installation, notes and recovery | [Integration guide](docs/INTEGRATIONS.md) |
| Exact repository revisions, APK comparison and protocol limits | [Compatibility audit](docs/COMPATIBILITY_AUDIT.md) |
| Real-device acceptance and automated checks | [Validation matrix](docs/VALIDATION.md) |
| Remote controls and diagnostics | [USB user guide](docs/USAGE.md) |
| Android Studio, command-line build and signing | [Build instructions](docs/BUILDING.md) |

The input APK is the signed 1.0.3 Light edition. This branch develops a separate installable debug build and an unsigned production variant. End-to-end physical acceptance of the candidate is open. Historical USB reports name the T-Embed Plus and Cardputer family. A generic Cardputer USB banner does not identify an ADV revision.

Created by TabGrinder. [Credits and component licenses](NOTICE.md) · [Project license](LICENSE) · [Authorized use](DISCLAIMER.md) · [Security reports](SECURITY.md)
