<div align="center">

# FluidU1 for Snapmaker U1

**Four toolheads at a glance. A live 3D view of your print. All on the original U1 touchscreen.**

[**Download FluidU1**](https://github.com/jarczakpawel/fluid-u1/releases/latest) · [**Install in a few steps**](#install-fluidu1) · [**Watch FluidU1 in action**](#fluidu1-in-action)

**[Download the FluidU1 1.5.0 offline wiki · 30 languages](https://github.com/jarczakpawel/fluid-u1/releases/download/v1.5.0/FluidU1-Wiki-1.5.0.zip)** · [SHA-256](https://github.com/jarczakpawel/fluid-u1/releases/download/v1.5.0/FluidU1-Wiki-1.5.0.zip.sha256)

Extract the ZIP, open **index.html** and choose your language. Includes 143 topics, 1,481 entries and 487 error codes.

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

| Watch the first layer in Live 3D | See the print grow |
| --- | --- |
| <img src="docs/media/live-3d.gif" width="420" alt="The nozzle draws the first layer in Live 3D and leaves a glowing trail while the view turns"> | <img src="docs/media/live-layers.gif" width="420" alt="Live 3D during a two-color print: the red half of a block grows layer by layer, sped up ten times"> |

| Skip the prime tower during a print | Choose the parts before you print |
| --- | --- |
| <img src="docs/media/skip-tower.gif" width="420" alt="The prime tower is skipped halfway. In Live 3D its printed part stays low while the block keeps growing"> | <img src="docs/media/choose-parts.gif" width="420" alt="Switching the prime tower off and on before a print and turning the plate in 3D"> |

| Start faster with a known spool | Try a theme from the gallery |
| --- | --- |
| <img src="docs/media/faster-start.gif" width="420" alt="The page before printing says that T0 and T2 are already measured, then a notice says that flow calibration was skipped"> | <img src="docs/media/theme-gallery.gif" width="420" alt="Downloading the Aurora theme on the printer and trying it on the Home screen"> |

| Check both colors in 3D | Pick the exact filament color |
| --- | --- |
| <img src="docs/media/two-colors-3d.gif" width="420" alt="A two-color block turns in the 3D view with its infill visible while the layer slider moves"> | <img src="docs/media/filament-color.gif" width="420" alt="Choosing a filament color from swatches, the full palette and RGB sliders"> |

| Preview full-screen alerts |
| --- |
| <img src="docs/media/alarm-preview.gif" width="420" alt="Previewing the horn and bell full-screen alert animations in FluidU1 settings"> |

| Flip Clock | Cuckoo Clock | Carousel Clock |
| --- | --- | --- |
| <img src="docs/media/flip-clock.gif" width="270" alt="The flaps of the Flip Clock screensaver fall when the minute changes"> | <img src="docs/media/cuckoo-clock.gif" width="270" alt="The Cuckoo Clock screensaver with a swinging pendulum"> | <img src="docs/media/carousel-clock.gif" width="270" alt="The Carousel Clock screensaver with scrolling hours, minutes and seconds"> |

## Install FluidU1

**FluidU1 1.5.0 targets the Snapmaker U1 on stock firmware 2.2.0.262.** Check **Settings → About → Firmware Version** before you start. If you're still on an older stock release, use the [Snapmaker firmware notes](https://wiki.snapmaker.com/en/snapmaker_u1/firmware/release_notes) to find the required OEM update. If you already run another custom firmware, follow its instructions for returning to stock before installing FluidU1. Files left behind by Extended Firmware or bespok3d are set aside during setup.

### Which file do I need?

Open [GitHub Releases](https://github.com/jarczakpawel/fluid-u1/releases/latest) and expand **Assets**.

| How you want to install | Pick this asset |
| --- | --- |
| **USB drive** | `FluidU1-AIO-v…-gpu.bin` |
| **Windows x64, portable** | `FluidU1-SSH-Installer-v…-windows-x86_64.exe` |
| **Windows x64, with a Start menu entry** | `FluidU1-SSH-Setup-…-x64.exe` |
| **macOS** | `FluidU1-SSH-Installer-v…-macos-arm64.dmg` for Apple silicon, `…-macos-x86_64.dmg` for Intel |
| **Linux x86_64** | `FluidU1-SSH-Installer-…-x86_64.AppImage` or `fluidu1-ssh-installer_…_amd64.deb` |

Use the **All-in-One .bin** as the printer update file. With the SSH installer the printer downloads that image by itself. The BIN Builder, component archives and manifests are for building or servicing releases. The `.sha256` files are for checking downloads.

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

The printer downloads the image straight from GitHub and checks it before installing. On our Wi-Fi that takes about a minute. If the connection drops, the installer continues from the same place. A printer without internet access gets the image from your computer.

The apps are not code-signed. If Windows shows SmartScreen, choose **More info → Run anyway**. On macOS, allow the app in **System Settings → Privacy & Security**.

### Updating FluidU1 later

Open **Settings → Updates** on the printer to check for new FluidU1 releases. You can also use a USB drive with the matching All-in-One image. Keep the printer powered until the update and restart are complete.

**Updating from 1.3.8 with multiACE on?** Turn it off first: **Settings → FluidU1 Labs → Printer options → multiACE → Apply**. Turn it back on after the update.

### Returning to the Snapmaker firmware

Open **Settings → Updates → Uninstall FluidU1** on the printer. Your timelapses and custom sounds stay on it.

## What makes FluidU1 feel different

### Graphics acceleration on the original hardware

We enabled the U1’s built-in Mali-G52 graphics processor and put it to work rendering interactive 3D views. The GPU draws the geometry, freeing CPU time for the rest of the interface. Rotate a model to check its orientation, zoom into the infill or tilt the bed mesh to see where the surface rises and dips. During a print, Live 3D draws the path as the nozzle moves. If you skip a part, the view keeps what was already printed and leaves out the rest.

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
- **Print later.** Tap the clock before you print and pick a time. The screen counts down, and the print won't start if the file, filament or nozzle has changed.
- **Start faster.** FluidU1 remembers the flow calibration of each spool. With the same spool, nozzle and print temperature it skips the measurement. In our two-color test the first layer started after 7 min 22 s instead of 14 min 15 s.
- **Print only what you need.** Before the start, switch parts off in the 3D view or on the list. You can also leave out the prime tower, even in the middle of a print. The filament then goes into the waste chute. If you skip the tower mid-print, take it off the bed.
- **Save the rest of a batch.** If one part comes loose, select it on the plate and exclude it while the others continue printing. This requires a job with object information.
- **Come back after a power cut.** The bed returns to its last temperature so the part stays in place. The nozzle stays cold until you tap **Resume**.
- **See what went wrong.** Open the Assistant from the bottom edge to review events and troubleshooting steps. Choose full-screen alerts for faults you want to spot from across the room.
- **Run another copy.** Clear the bed, then use Quick Print Again from the completion screen to repeat the job. A **Changes** badge shows what is different since the last good print.
- **Switch it off when you're done.** FluidU1 can turn a smart plug off after the print, once the nozzles are cool.
- **Let the printer read the spool.** FluidU1 reads tags from Snapmaker, Bambu Lab, Creality, Anycubic, Qidi, Elegoo, TigerTag, OpenSpool, OpenPrintTag, OpenTag3D and others, with nothing to set up. Factory Prusament tags use a different kind of chip that the U1 reader can't read.
- **Know if the spool will last.** Enter the address of your Spoolman once. After that FluidU1 compares the filament in the file with what is left on the spool. It warns you before the print, shows how long the filament will last and reminds you 15 minutes before it ends.
- **Change your mind mid-print.** Temperature, fan and speed changes made by hand stay until the end of the print. **Undo changes** brings back the values from the file. Macros and timelapse can be started while printing.
- **Go hotter on the bed.** You can set up to 115 °C. The factory limit is 100 °C, so above it FluidU1 shows a warning and you carry on at your own risk.
- **Look after the printer.** FluidU1 reminds you when it's time to clean and lubricate, and shows the steps.
- **Pick any color.** Choose one of 24 swatches, set the RGB values or use the full palette. FluidU1 finds the closest color name in your language.
- **Lock the screen.** Set a PIN so nobody changes a running print by accident.
- **Get going again.** If an add-on keeps the printer from starting, choose **Start without plugins** on the screen, or plug in a USB drive with an empty file named `fluidu1-safe-start.txt`. Nothing gets deleted.
- **Make the screen yours.** Choose from 30 languages on the printer and in Remote. Adjust brightness, schedule night mode, choose a clock for the screensaver, pick an accent color and put frequently used actions in your shortcuts.

### Themes

Open **Settings → Appearance → Themes**, tap **Sync** and pick a theme. **Try** shows it for two minutes. It stays only if you tap **Keep**.

You can also design your own. The **Theme Creator Kit**, the SDK and Theme Studio for Windows, macOS and Linux are in the [release assets](https://github.com/jarczakpawel/fluid-u1/releases/latest). Try your design on the printer first and keep it there, without sharing it.

<details>
<summary><strong>Print screen, 2D layer preview and FluidU1 Remote</strong></summary>
<br>
<img src="docs/media/print.png" width="375" alt="FluidU1 print screen with model thumbnail, toolhead temperatures and print controls">
<img src="docs/media/layers.png" width="375" alt="FluidU1 G-code layer preview with a layer slider">
<img src="docs/media/remote.png" width="375" alt="FluidU1 Remote panel with View only and Control modes">
</details>

## Your printer in the browser

Open `http://<printer IP>/` on a computer or phone in the same network. The web panel is made of tiles. Move them, resize them and save your own layouts.

<img src="docs/media/web-panel.png" width="850" alt="FluidU1 web panel with the four toolheads, printer screen, 3D model, temperatures and shortcuts">

- **Watch and control.** Start a print, change temperatures, move the axes, check the bed mesh and run macros.
- **Look before you print.** Browse your files and turn the model around in 3D. Go through it layer by layer, or show only one toolhead.
- **Open a toolhead with a guide.** Pick a job and follow the steps on a 3D model of the U1.
- **Write spool tags.** Save the brand, material and color on a tag. The original is backed up first.
- **Get notified.** Send messages to ntfy, Telegram, Discord, Pushover and others.
- **Back up your settings.** Save them to a file or a USB drive and restore them later.
- **Line up the next prints.** Nothing in the queue starts by itself. You start each print once the bed is clear.
- **See the printer screen.** Turn on FluidU1 Remote in **Settings → FluidU1 Labs**. Watching needs no code. For **Control**, enter the PIN you set on the printer.

<img src="docs/media/web-3d.png" width="850" alt="A two-color block in the 3D G-code view of the web panel, with layers and visible toolheads">

The panel is available in English and Polish. Fluidd is at `http://<printer IP>/fluidd/` and Mainsail at `http://<printer IP>/mainsail/`. Both can show the printer's screen on their dashboards.

## Quiet mode

Open **Settings → Quiet mode** and choose **Quiet** or **Ultra quiet**. Fans slow down where they can, and the motion is smoothed so the motors hum less.

<img src="docs/media/quiet-mode.png" width="420" alt="Quiet mode page with Off, Quiet and Ultra quiet">

| Compared with the factory settings after calibration | Quiet | Ultra quiet |
| --- | --- | --- |
| Fans | 7 dB quieter | 8 dB quieter |
| Fast travel moves | 12 dB quieter | 13 dB quieter |
| Tool change | 5–6 dB quieter | 5–7 dB quieter |
| Printing | 5–6 dB quieter | 5–7 dB quieter |
| Print time | 1–3% longer | 4–10% longer |

We measured these on our own U1 with a microphone next to it. Print times are calculated from sliced files.

## FluidU1 Labs

- **FluidU1 Android.** Use an Android tablet or phone as a screen for the printer. Open `http://<printer IP>/tablet/` on the device, install the app and connect a USB cable to the printer. Later versions install over the same cable. The tablet's camera can also be a camera for the printer.
- **External Display.** Connect a monitor through a USB to HDMI adapter with the MS9133 chip. Touch monitors work too.
- **Tailscale and OctoEverywhere.** Reach your printer from outside your home. Scan the QR code on the printer and sign in with your own account.
- **AI Connect.** Connect your own AI assistant to the printer. You approve it on the touchscreen and choose what it may do. It is off by default.
- **Camera and timelapse.** Open the live MJPEG stream in a compatible browser on your local network. Adjust the picture of each camera and turn on an RTSP stream for recorders. Browse finished timelapses on the printer and export a clip to USB.
- **[Snapphonic](https://github.com/DominikaJakubczyk/snapphonic).** Hear a melody when a print ends or something goes wrong, played by the motors.
- **Screen recording.** Record a workflow or capture a problem for a bug report. The floating controls stay accessible on the touchscreen and out of the recording.
- **Audio.** With a compatible speaker, assign sounds to printer events or listen to internet radio.
- **Integrations.** Spoolman, BMCU, multiACE, Panda Breath, Panda PWR, WLED and more work with FluidU1. Turn on the ones you have the hardware for.

## Feedback

[Open an issue](https://github.com/jarczakpawel/fluid-u1/issues/new) with your FluidU1 version from **Settings → About**, the U1 firmware version, and the steps that reproduce the problem. A photo or short clip of the screen helps with visual and touch issues.

Created by **Paweł Jarczak** and **Damian Borkowski**. FluidU1 is an independent community project for the Snapmaker U1.

## FluidU1 Games

When your U1 is idle, you can play games on its built-in display. Pick a title below and follow its README to prepare a USB drive, check the controls and see which files you need from your own copy of the game.

| Category | Repositories |
| --- | --- |
| First-person shooters | [DOOM](https://github.com/AlphaStudioDE/Doom-1-Fluid-U1) · [DOOM II](https://github.com/AlphaStudioDE/Doom-2-Fluid-U1) · [DOOM 3](https://github.com/AlphaStudioDE/Doom-3-Fluid-U1) · [Quake III Arena demo](https://github.com/AlphaStudioDE/Quake-III-Fluid-U1) |
| Action RPG | [Diablo + Hellfire](https://github.com/AlphaStudioDE/Diablo-Hellfire-Fluid-U1) |
| Turn-based strategy | [Heroes of Might and Magic III](https://github.com/AlphaStudioDE/Heroes-III-Fluid-U1) |
| Console emulators | [Retro Games](https://github.com/AlphaStudioDE/Retro-Games-Fluid-U1) |
| Grand Theft Auto developer kits | [GTA III](https://github.com/AlphaStudioDE/GTA-III-Fluid-U1) · [Vice City](https://github.com/AlphaStudioDE/GTA-Vice-City-Fluid-U1) · [San Andreas](https://github.com/AlphaStudioDE/GTA-San-Andreas-Fluid-U1) |
