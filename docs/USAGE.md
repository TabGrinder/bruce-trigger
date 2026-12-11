# Using Bruce Trigger

## Before connecting

Keep Bruce on its main menu with a supported theme selected. Close a running script and disconnect other serial terminals. Use a data-capable cable and an OTG adapter if the phone needs one. A charge indicator alone does not confirm a USB data link.

Tap **CONNECT** and grant the Android USB request. If several compatible USB devices appear, choose the board you want. The app checks the active theme. A custom or unreported theme opens **Firmware menu view**. This view also opens for T-Embed build `1603cf3`. It reads the current selection over USB. A matching packaged theme supplies the art. If the theme is unknown, you still see the menu labels. SELECT in this mode uses the physical screen.

On a native-capable build with a confirmed default theme, **Start mirror** checks the firmware capture API. **Navigation only** leaves the physical screen in charge. To start capture later, return Bruce to the main menu and select **Settings → Start mirror**.

## Controls

| Control | Action |
| --- | --- |
| Dial rim or PREV / NEXT | Move through the menu. |
| Dial center or SELECT in expanded view | Activate the highlighted item. If the mirror is incomplete, the app asks whether you want to use the board screen. |
| EXIT | Go back one level in Bruce. Android Back navigates the phone app. |
| Settings → Additional controls | Send Up, Down, Previous page or Next page where Bruce supports them. |
| Settings → Mirror display | Auto fits the view. Crisp enlarges by whole pixels when there is room. Smooth filters the scaled image. Expand mirror gives the LCD image more space. |

## Ending a session

For a confirmed capture stop, return to the Bruce main menu, choose **Settings → Stop mirror**, then tap **DISCONNECT**. Disconnecting the cable or leaving the app releases the phone's USB connection. Bruce can continue logging its display. At the next connection, the app can stop that earlier capture after it verifies the main menu. If the previous interpreter never confirmed its exit, restart Bruce physically before confirming the restart dialog.

## Troubleshooting

| What you see | What to check |
| --- | --- |
| No supported USB device | Try a data cable, enable OTG, and select Serial USB in Bruce when available. The app expects native Espressif USB CDC. USB-to-UART adapters use a different interface. |
| Connected, waiting for screen data | Try NEXT once to trigger a redraw. The first complete screen needs reported geometry and a full-screen clear. |
| Connected, main menu unconfirmed | Use the board or EXIT to leave a tool, submenu or dialog. Then choose Start mirror. |
| Screen incomplete | Check the physical display. Packaged theme images match by path and geometry. Other image paths, sprite output and missing drawing records can leave the view incomplete. Return to the default theme for a baseline check. |
| A command times out or USB detaches | Check the board display, return to the main menu and reconnect. The app does not replay commands whose outcome is unknown. |

**Device → Diagnostics → Connection report** shows the firmware's board name, USB interfaces, received packets and the last capture result. **Copy** puts the report on the Android clipboard. Stop the mirror before using the Info, Memory or Storage queries.

The phone stores the last verified board name, the display preference and any existing local notes in app-private storage. **Settings → Clear saved device name** forgets the label. **Saved notes** appears only when previous records exist. You can read, export or delete an individual note there. The app has no analytics or background capture service.

For card installation and note editing, see the [companion content guide](INTEGRATIONS.md).
