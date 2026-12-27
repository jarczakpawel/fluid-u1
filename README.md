<div align="center">

# FluidU1 for Snapmaker U1

**Four toolheads at a glance. A live 3D view of your print. All on the original U1 touchscreen.**

[**Download FluidU1**](https://github.com/jarczakpawel/fluid-u1/releases/latest) · [**Install in a few steps**](#install-fluidu1) · [**Watch FluidU1 in action**](#fluidu1-in-action)

<p>
  <img src="docs/media/home.png" width="480" alt="FluidU1 Home with all four toolheads, temperature and filament status">
</p>

</div>

Scroll through a folder full of prints, open a model and drag through its layers. Check the colors loaded in all four heads. Once the print starts, watch the nozzle trace the first layer in Live 3D.

We unlocked the **Mali-G52 GPU** inside the U1, synchronized drawing with the display’s **45 Hz refresh cycle** and rebuilt the way the interface responds to touch. You can feel the difference as soon as you flick through a long file list. The text stays together as it moves, and you can stop the list where you want it.

## FluidU1 in action

These clips show FluidU1 in use on a Snapmaker U1. Some are sped up to show the full interaction in a short loop.

| Browse the four toolheads | Change the look of FluidU1 |
| --- | --- |
| <img src="docs/media/toolheads.gif" width="420" alt="The full FluidU1 Home screen follows the selected toolhead and updates its filament and temperature cards"> | <img src="docs/media/appearance.gif" width="420" alt="Dragging the accent color slider changes the color preview in FluidU1 settings"> |

| Pan and zoom the 3D bed mesh | Rotate the model and scrub its layers |
| --- | --- |
| <a href="docs/media/bed-mesh.png"><img src="docs/media/bed-mesh-in-motion.gif" width="420" alt="A measured 3D bed mesh moves and zooms in response to touch controls"></a> | <img src="docs/media/gcode-3d.gif" width="420" alt="The G-code Viewer rotates a FluidU1 nameplate and switches between the finished surface and earlier infill layers"> |

| Follow the nozzle in Live 3D | Preview full-screen alerts |
| --- | --- |
| <img src="docs/media/live-3d.gif" width="420" alt="During a print, the nozzle marker moves and the rendered first layer fills in behind it"> | <img src="docs/media/alarm-preview.gif" width="420" alt="Previewing the horn and bell full-screen alert animations in FluidU1 settings"> |

## Install FluidU1

**FluidU1 1.0.17 targets the Snapmaker U1 on stock firmware 2.2.0.262.** Check **Settings → About → Firmware Version** before you start. If you're still on an older stock release, use the [Snapmaker firmware notes](https://wiki.snapmaker.com/en/snapmaker_u1/firmware/release_notes) to find the required OEM update. If you already run another custom firmware, follow its instructions for returning to stock before installing FluidU1.

### Which file do I need?

Open [GitHub Releases](https://github.com/jarczakpawel/fluid-u1/releases/latest) and expand **Assets**.

| How you want to install | Pick this asset |
| --- | --- |
| **USB drive** | `FluidU1-AIO-v…-gpu.bin` |
| **Windows x64, portable** | `FluidU1-SSH-Installer-v…-windows-x86_64.exe` |
| **Windows x64, with a Start menu entry** | `FluidU1-SSH-Setup-…-x64.exe` |
| **macOS** | `FluidU1-SSH-Installer-v…-macos-arm64.dmg` for Apple silicon, `…-macos-x86_64.dmg` for Intel |
| **Linux x86_64** | `FluidU1-SSH-Installer-…-x86_64.AppImage` or `fluidu1-ssh-installer_…_amd64.deb` |

Use the **All-in-One .bin** as the printer update file. The SSH app can download that image for you. The BIN Builder, component archives and manifests are for building or servicing releases. The `.sha256` files are for checking downloads.

### Option A · USB drive

1. Download the All-in-One `.bin` for your firmware base. You can compare its SHA-256 with the accompanying `.bin.sha256`.
2. Copy the `.bin` to the root of a USB drive without extracting it, then plug the drive into the U1.
3. With the printer idle, open **Settings → About → Firmware Version → Local Update**.
4. Select the **FluidU1** `.bin`, confirm the update and leave the printer powered until it has restarted and FluidU1 is running.

[Snapmaker's Local Update instructions](https://wiki.snapmaker.com/en/snapmaker_u1/firmware_update_procedure)

### Option B · SSH installer

1. On the printer, open **Settings → Maintenance → Root Access**, accept the prompt and enable access.
2. Open the installer on a computer connected to the same local network as your U1. On Linux, make the AppImage executable before opening it.
3. Choose a FluidU1 release and select your printer. If the search cannot find it, enter the IP shown in the printer's network settings.
4. Click **Install** and leave the printer powered until it has restarted and FluidU1 is running.

The apps are not code-signed. If Windows shows SmartScreen, choose **More info → Run anyway**. On macOS, allow the app in **System Settings → Privacy & Security**.

### Updating FluidU1 later

Open **Settings → Updates** on the printer to check for new FluidU1 releases. You can also use a USB drive with the matching All-in-One image. Keep the printer powered until the update and restart are complete.

### Returning to the Snapmaker firmware

Open **Settings → Updates → Uninstall FluidU1** on the printer.

## What makes FluidU1 feel different

### Graphics acceleration on the original hardware

We enabled the U1’s built-in Mali-G52 graphics processor and put it to work rendering interactive 3D views. The GPU draws the geometry, freeing CPU time for the rest of the interface. Rotate a model to check its orientation, zoom into the infill or tilt the bed mesh to see where the surface rises and dips. During a print, Live 3D draws the path as the nozzle moves.

### Smooth scrolling without screen tearing

The U1 display refreshes 45 times per second. The older factory interface updated about 30 times per second, so successive frames could stay on screen for different lengths of time. FluidU1 matches its animation timing to the panel and tracks where the LCD is scanning. Timing the screen updates this way prevents the visible split we used to see when scrolling through G-code files.

### A lighter touch

FluidU1 reads incoming touch events as they arrive. A wider touch target makes the narrow scrollbar easier to grab, and lifting your finger after a drag leaves the file underneath closed. If the event-driven input path becomes unavailable, the interface falls back to timed input checks.

In a controlled test on a physical U1, **median touch-event pickup time fell from 8.35 ms to 0.08 ms**. We measured the delay between Linux reporting an input event and the interface reading it. The test used scripted gestures and compared two versions of FluidU1. The display takes additional time to show the result.

### Less work for the CPU

For large folders, FluidU1 reuses a small set of tiles as you scroll and loads thumbnails in the background. It also caches image information and font measurements. In a separate U1 test, blending two screen snapshots took **1.03 ms instead of 4.79 ms** with identical output pixels.

## From the first layer to the next print

- **Find your file.** Browse local storage, USB or FTP. Switch between a list and a thumbnail grid. Return to the same scroll position when you go back.
- **Catch a mismatch early.** Swipe in from the left to compare the job’s material and color requirements with the four loaded toolheads. The wizard flags missing information and asks you to check that the bed is clear.
- **Check a specific layer.** Inspect the toolpath in 2D and schedule a pause before a chosen layer on compatible jobs. The original G-code stays intact.
- **Save the rest of a batch.** If one part comes loose, select it on the plate and exclude it while the others continue printing. This requires a job with object information.
- **See what went wrong.** Open the Assistant from the bottom edge to review events and troubleshooting steps. Choose full-screen alerts for faults you want to spot from across the room.
- **Run another copy.** Clear the bed, then use Quick Print Again from the completion screen to repeat the job.
- **Check in from another room.** Pair a phone or computer over your local network. FluidU1 Remote offers **View only** and **Control** modes. Compatible browsers can also show notifications.
- **Make the screen yours.** Choose from 30 languages on the printer and in Remote. Adjust brightness, schedule night mode, pick an accent color and put frequently used actions in your shortcuts.

<details>
<summary><strong>Print screen, 2D layer preview and FluidU1 Remote</strong></summary>
<br>
<img src="docs/media/print.png" width="375" alt="FluidU1 print screen with model thumbnail, toolhead temperatures and print controls">
<img src="docs/media/layers.png" width="375" alt="FluidU1 G-code layer preview with a layer slider">
<img src="docs/media/remote.png" width="375" alt="FluidU1 Remote panel with View only and Control modes">
</details>

## FluidU1 Labs

- **FluidU1 Android.** Use an Android tablet or phone as a screen for the printer. Open `http://<printer IP>/tablet/` on the device, install the app and connect a USB cable to the printer.
- **Camera and timelapse.** Open the live MJPEG stream in a compatible browser on your local network. Browse finished timelapses on the printer and export a clip to USB.
- **Screen recording.** Record a workflow or capture a problem for a bug report. The floating controls stay accessible on the touchscreen and out of the recording.
- **Audio.** With a compatible speaker, assign sounds to printer events or listen to internet radio.
- **Add-ons.** Browse compatible extensions from the touchscreen while the printer is idle. Some integrations require additional hardware or a separate download.

## Feedback

[Open an issue](https://github.com/jarczakpawel/fluid-u1/issues/new) with your FluidU1 version from **Settings → About**, the U1 firmware version, and the steps that reproduce the problem. A photo or short clip of the screen helps with visual and touch issues.

Created by **Paweł Jarczak** and **Damian Borkowski**. FluidU1 is an independent community project for the Snapmaker U1.

## Fluid Games

When your U1 is idle, you can play games on its built-in display. Pick a title below and follow its README to prepare a USB drive, check the controls and see which files you need from your own copy of the game.

| Category | Repositories |
| --- | --- |
| First-person shooters | [DOOM](https://github.com/AlphaStudioDE/Doom-1-Fluid-U1) · [DOOM II](https://github.com/AlphaStudioDE/Doom-2-Fluid-U1) · [DOOM 3](https://github.com/AlphaStudioDE/Doom-3-Fluid-U1) · [Quake III Arena demo](https://github.com/AlphaStudioDE/Quake-III-Fluid-U1) |
| Action RPG | [Diablo + Hellfire](https://github.com/AlphaStudioDE/Diablo-Hellfire-Fluid-U1) |
| Turn-based strategy | [Heroes of Might and Magic III](https://github.com/AlphaStudioDE/Heroes-III-Fluid-U1) |
| Console emulators | [Retro Games](https://github.com/AlphaStudioDE/Retro-Games-Fluid-U1) |
| Grand Theft Auto developer kits | [GTA III](https://github.com/AlphaStudioDE/GTA-III-Fluid-U1) · [Vice City](https://github.com/AlphaStudioDE/GTA-Vice-City-Fluid-U1) · [San Andreas](https://github.com/AlphaStudioDE/GTA-San-Andreas-Fluid-U1) |
