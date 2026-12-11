# Credits and notices

Bruce Trigger is an independent Android companion by TabGrinder. The project retains its [GNU Affero General Public License, version 3](LICENSE) and the [original MIT copyright notice](LICENSE-MIT.txt). Open **Settings → Help & about → Open-source notices** in the app to read the project licenses and display notices.

| Component | Origin and terms |
| --- | --- |
| Bruce display protocol | The app communicates with the existing [Bruce firmware](https://github.com/BruceDevices/firmware). The firmware is installed separately on the board. |
| Classic GLCD font | The 1,280-byte font table in `StockGlyphs.java` comes from the TFT_eSPI copy in Bruce, commit `ba519c936c87b89c9c667c15b932d7faca5360d5`, path `lib/TFT_eSPI/Fonts/glcdfont.c`. The [Adafruit and TFT_eSPI notices](app/src/main/res/raw/glcd_license.txt) accompany the font. |
| LCD raster fixtures | The fixture pixel data was generated from TFT_eSPI in Bruce commit `1603cf3c6d3472dfe4bf5af7f0dd2abdf82bcac7`. The [TFT_eSPI license](tests/fixtures/TFT_eSPI-LICENSE.txt) accompanies the fixture. |
| Gradle Wrapper | The wrapper scripts and JAR are distributed under the [Apache License 2.0](gradle/wrapper/LICENSE.txt). |

Hardware names belong to their respective owners. See the [LILYGO T-Embed CC1101 project](https://github.com/Xinyuan-LilyGO/T-Embed-CC1101) and [M5Stack Cardputer-Adv documentation](https://docs.m5stack.com/en/core/Cardputer-Adv) for hardware details.

## Companion content

Pocket Buffer, TabGrinder Arcade and Bruce Firmware Themes are distributed under their respective MIT notices. The build packages each original notice, accessible from **Companion content → Third-party notices**. Installing on a card also places the corresponding notice alongside the content group. The unchanged bytecode and install artwork originate at the exact commits linked in the [audit](docs/COMPATIBILITY_AUDIT.md). Corresponding readable editor and game sources and their build tools are available there. Pocket Buffer credits GNU nano's authors as its design inspiration and Fabrice Bellard and Charlie Gordon for MicroQuickJS. Franchise names, characters and trademarks in the fan-art collection belong to their respective rights holders.
