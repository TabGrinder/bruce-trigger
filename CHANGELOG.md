# Changelog

## 1.0.4 · Companion Edition candidate

- Debug fix1 reads active menus and theme manifests without starting native capture on the T-Embed build that reset in field testing. The header clears the device name on disconnect.
- Added the board-specific content catalog, verified card installation and Pocket Buffer document editing.
- Added lookup of the published 16 menu images per theme in the native display stream and retained the existing USB controls and capture lifecycle.
- Pinned the three upstream source trees and added package verification, failure-path tests and Android bitmap decoding checks.

## 1.0.3 · Light Edition

- Added native menu mirroring for the Cardputer-ADV profile alongside T-Embed CC1101 and CC1101 Plus. Capture uses the board identity, a main-menu check and a short firmware capability probe.
- Removed game launchers, game controls, bundled scripts, sprite rendering, custom-theme transfers and theme imports. The app keeps the rotary control, menu navigation and native display capture.
- Added Auto, Crisp and Smooth scaling and an expanded mirror with PREV, NEXT, SELECT and EXIT. Changing the view preserves the USB connection.
- The capability check only tests the serial capture functions it uses. The app does not scan device storage during mirror setup.
- Kept bounded CDC reads, explicit start and stop acknowledgements, and recovery for a capture left running after disconnect. Pending navigation is discarded when a connection ends.
- The production package remains `com.tabgrinder.brucetrigger`. Version code 103 updates the GitHub v1.0.2 package.
