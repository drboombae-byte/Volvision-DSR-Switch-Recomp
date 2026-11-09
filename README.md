# DARK SOULS REMASTERED — Android (Nintendo Switch version, native ARM64 loader)

Runs the game's original ARM64 code (`exefs/main`) directly on an ARM64 Android device.
Package `com.dsr.volyre.vision`.

**Credits:** Vladmirmakarov · Volyre Technologies

| | |
|---|---|
| Website | [www.volvisionmods.com](https://www.volvisionmods.com) |
| Telegram | [t.me/drboombae](https://t.me/drboombae) |
| YouTube | [youtube.com/@volyre](https://youtube.com/@volyre?si=Y1oPEF4IrYY1SX5z) |

> [!IMPORTANT]
> **No game files are included for obvious reasons. You must obtain a legal copy of the Nintendo Switch version of Dark Souls: Remastered on your own, I cannot help you with this step.**

**NOTE: THE ASSISTANCE OF AI WAS HEAVILY USED DURING THIS PROJECT.**

## Launcher

Opening the app shows a boot screen (the game does **not** start by itself). From there:

- **PLAY** — starts the game (it runs in its own process; backing out returns to the launcher).
- **GRAPHICS** — quality preset (very low to ultra: texture quality + filtering), display mode (original 16:9 / 21:9 /
  stretch), texture quality, anisotropic filtering, scaling filter, frame rate cap (30 / 45 / 60), gamma, exposure,
  frame presentation mode (mailbox / fifo / fifo relaxed / immediate), async shader compiling, threaded rendering,
  performance cores, render thread pinning, audio smoothing.
- **CONTROLS** — on-screen touch controls (on/off, opacity, size) and the controller A/B layout.
- **DRIVER** — system Vulkan driver or a custom driver (see below).
- **GAME FILES** — shows whether the game was found, lets you pick any game folder.
- **SETTINGS** — launcher music on/off (top of the list), full screen, FPS counter and FPS lock.
- **CREDITS** — credits, links, music credit and a build check (official / re-signed).

The website link **www.volvisionmods.com** sits under the logo on the left. When the app starts it always plays the intro video
(`android/app/src/main/assets/intro.mp4`, packed uncompressed in the APK and streamed from it; 16:9 with the aspect ratio kept;
"TAP TO SKIP" appears after 5 seconds; there is no option to turn it off). Without the file in a build, the launcher just
opens. It then loops `dsrbgm.opus` in the launcher only. The music pauses when the app is minimised and never plays during
the game. A copy of either file placed in `android/app/src/main/assets/` is used when the Download file is absent.

All options are saved to `Download/DSRNative/settings.txt` (you can still edit the file by hand).

## Touch controls

Left stick, d-pad, A / B / X / Y, L / R / ZL / ZR, + / −, L3 / R3 are drawn over the game. Drag on empty screen
space to move the camera.

The controls are drawn in their own overlay window (the game owns the main window's surface, so ordinary views never
showed). They follow the connected controller automatically (**CONTROLS → HIDE WITH CONTROLLER**): shown when no controller is
connected, hidden when one connects, shown again when it disconnects, shown temporarily when you touch the screen, and hidden
again at the next controller button press. Devices with a built-in gamepad count as having a controller.

## Pause menu, layout editor, FPS counter

The small **II** button at the top centre (or the Android Back key) pauses the game and opens the pause menu: **RESUME**,
**TOUCH CONTROLS** (on/off, opacity, size, **EDIT LAYOUT**, restore default), **FPS COUNTER**, **PERFORMANCE** and quit.
While paused the game stops advancing and its audio waits. The editor lets you drag each control, tap one to select it and
change its size and opacity, then SAVE (stored as `touch_layout` in settings.txt) or CANCEL. The dashed rectangle is the
16:9 game picture; controls are kept clear of camera cut-outs.

The FPS counter has position, size, colour, opacity, text style, background and refresh options (`fps_*` in settings.txt),
all settable in the launcher and in game. **FPS lock** offers 30 / 45 / 60 only: the game's frame timing in this port cannot
run faster, so 90 / 120 / unlimited are not offered. The lock is read when the game starts.

## Graphics presets, display modes, camera

- **Quality presets** set texture quality (a mip LOD bias added to every sampler: 1.5 very low … 0 high, -0.25 ultra) and
  anisotropic filtering (off / 2x … 16x) in the renderer; both can also be set one by one.
- **Display mode**: *original 16:9* (default, never stretched), *21:9 (stretched)* and *stretch to fill*. The game only
  draws 16:9, so the last two scale the finished picture; a real ultrawide view needs the game's camera projection and UI
  patched, which is not done. It can be changed from the pause menu while playing.
- **Touch camera**: a swipe turns the camera by finger speed (like a trackpad) and stops when the finger stops; sensitivity,
  horizontal / vertical sensitivity, smoothing and inversion are in CONTROLS and in the pause menu.
- **Not offered, on purpose**: render scale and shadow quality (the game picks its own render resolution and shadow
  settings; it always runs at 720p), frame generation and FSR (the renderer ends in a plain image blit with no motion
  vectors; adding either would need new compute pipelines and would add input latency), and cheats (they need memory
  addresses of this game build, which the project does not contain).
- **Render-target diagnostics**: the log lists every big render target the game creates (`render target WxH ...`).

## Offset finder (for modders)

Pause menu > **OFFSET FINDER** is a small memory scanner for finding where the game keeps a value (HP, stamina, souls...):
first scan for a number the game shows, let it change, scan again with the new number (or CHANGED / DECREASED ...), repeat
until a few addresses are left, then **WRITE REPORT**. The report (`Download/DSRNative/offsets/scan_*.txt`) lists the addresses as
`main+0x...` image offsets (the same offsets as in Ghidra), the memory around each one (max HP, stamina and so on usually
sit next to the HP), and the static pointer chains (`main+S -> +a -> +b`) that survive a restart. **DUMP MAIN DATA** writes the
writable part of the main image. The finder only reads memory; it never writes to the game. The engine is
`src/runtime/memscan.cpp` and is covered by the `memscan` test.

## Stale UI squares

Faded square patches in the UI came from textures that changed only in a small area (an icon or glyph written into an atlas):
the quick change check samples a few spots and missed them. Textures up to 1 MB are now also hashed completely when they are
checked (2 MB of hashing per command list at most) and re-uploaded when only an unsampled part changed; the log says
`changed in an unsampled area` each time this happens.

## Update channel

The launcher checks `volvision-api...workers.dev/api/update-check` once per start (in the background, 7 s timeout, silent
when offline) and offers "Update Now" (opens the store page in the browser) when a newer version exists. Implemented in
`VolvisionUpdateChannel.java`; the app version is `versionName` (`1.0.<build number>`).

## Screen

**SETTINGS → FULL SCREEN** (default on) draws edge to edge under the camera cut-out with the system bars hidden; off keeps the
bars and avoids the cut-out. The game picture is always fitted to its original 16:9 shape (never stretched).

## Custom drivers

Custom Vulkan drivers (for example Turnip builds) work on **Qualcomm Adreno** GPUs only, through
[libadrenotools](https://github.com/bylaws/libadrenotools). Open **DRIVER** and import a driver `.zip` (it needs a
`meta.json` with `libraryName`, as Turnip driver packages have), or drop the zip into
`Download/DSRNative/drivers/` and open the DRIVER screen. Select it in the list; hold an entry to delete it.
If a driver fails to load the game falls back to the system driver (see the log).

## Status

**Must use v1.0.0 version of Dark Souls: Remastered for Nintendo Switch.**

Very early development. Expect many visual bugs and minor performance issues.

The only test device so far has been an AYN Thor Base model, so I cannot guarantee that this will work on any other device. Should hopefully work however with Snapdragon + Adreno chips.

Highly doubt this works on Mali GPUs.

I also haven't tested the v1.0.3 update for the game yet.



## How does it run?

Tested areas have been the Undead Burg, Firelink Shrine, and the Undead Asylum. **>6GB of RAM Recommended**

> [!IMPORTANT]
> Expect texture flickering and stuttering upon rendering in new areas. This will most likely happen the first time you load the game. Once loaded there should be no more glitching.

Runs at the Switch's handheld resolution of 720p. The 1080p (docked) mode was removed: it rendered broken.

The game is mostly playable with a very stable **60FPS** in all of my testing. Temps average around the **60c~** mark, and RAM usage is low. There are however, many minor graphical glitches that will be hopefully ironed out on later releases.

I have yet to test later areas in the game so don't expect performance to be entirely perfect.

## Working features

- [x] Working cutscenes and in-game rendering
- [x] Full controller support
- [x] Working lighting
- [x] Fully working audio, including NPC voice lines and sound effects
- [x] Stable 60FPS (on my test device at least)
- [x] Mailbox frame presentation for lower input latency


- [x] Boot screen with all graphics options
- [x] On-screen touch controls
- [x] Custom Vulkan driver support (Adreno)
- [x] User-selected game directory
- [x] Automatic touch controls (hide / show with a controller), pause menu, touch layout editor
- [x] Configurable FPS counter, full screen / cut-out handling, intro video, launcher music
- [x] 720p (1080p removed)

## Planned features
- [ ] Higher quality audio patch
- [ ] Further performance optimizations
- [ ] Support for more phone gpus and chipsets (Mali)

## Logs

Every launch writes a log file to the phone's shared storage:

```
Download/DSRNative/logs/dsr_YYYYMMDD_HHMMSS.txt
```

It contains device info, every runtime message, and (if the app crashes) a crash report with the
faulting address translated to `main+0x...` offsets (look these up in Ghidra with the ELF from
`tools/mkelf.py`), registers and a frame-pointer backtrace. Lines are written immediately, so the
file is complete even after a crash. The same output also goes to logcat (`adb logcat -s "DSR/*"`).






## Installing game files on the device
> [!NOTE]
> The launcher creates `Download/DSRNative/settings.txt` with every setting and its explanation.


> [!IMPORTANT]
> You must extract the games **romfs** and **exefs** files to play the game. There many ways to do this, but i recommend using Ryujinx (Ryubing) on Windows to obtain this from your own game dump.


Install the APK, open it and allow file access (the launcher asks on the first start), then place the game files inside:

```
Download/DSRNative/game/
```

If the **game** folder does not exist, you must create it. Or keep the files anywhere you like and choose the folder in
**GAME FILES → SELECT GAME FOLDER**.

Inside the **game** folder must be the extracted **romfs** files, along with the folders **movww**, **movjp**, and **exefs**. You must create the **exefs** folder and place your extracted **exefs** files inside.


## Known issues

>[!NOTE]
>If your A and B inputs seem to be swapped on a physical controller, set **CONTROLS → CONTROLLER A / B** to "BY POSITION".


- [ ] Buggy fogwalls
- [ ] NPC or player models sometimes disappearing during death animation
- [ ] Resting at a bonfire screen effect can be glitched
- [ ] Heavy effects, such as during boss fights, can cause big empty squares on screen
- [ ] Sometimes NPC's faces can appear buggy
- [ ] Cutscenes can sometimes still appear glitched



## Building

**GitHub Actions (no local tools needed)** — push this repo to GitHub. Every push runs
`.github/workflows/build.yml`, which builds the debug APK (download it from the run page under
*Artifacts*) and runs the runtime tests on x86-64 and arm64. You can also
start a build by hand from the *Actions* tab (*Build* → *Run workflow*).
Do not commit game files: the repo only contains source code, and `.gitignore` blocks game data.

**Android Studio** — open `android/` in Android Studio (with NDK + CMake installed) and run. Or from a shell
with the Android SDK configured: `cd android && gradle assembleDebug`.
Requirements: arm64-v8a device, Android 10 (API 29) or newer.

**Host tool** (Linux): builds the same loader and HLE layer for a dry run against the real game files:

```
cmake -S . -B build-host && cmake --build build-host -j
./build-host/dsr_dryrun /path/to/DarkSoulsR --list --verbose
```

On x86 it maps/relocates/binds and prints the import coverage report. On an arm64 Linux machine `--run` executes the game the same way the APK does (useful for debugging HLE without a phone).

Custom driver support downloads libadrenotools while configuring (or put a `git clone --recursive` of it in
`third_party/libadrenotools`); `-DDSR_CUSTOM_DRIVERS=OFF` builds without it. The Vulkan backend calls `vk*` through
trampolines (`src/hle/nvn/vk_shim_arm64.S`); after adding a new `vk*` call run `python3 tools/gen_vk_shim.py`.

## Credits

Vladmirmakarov · Volyre Technologies — [www.volvisionmods.com](https://www.volvisionmods.com) ·
[Telegram](https://t.me/drboombae) · [YouTube](https://youtube.com/@volyre?si=Y1oPEF4IrYY1SX5z)

Dark Souls is a trademark of FromSoftware and Bandai Namco Entertainment. This project is not affiliated with or
endorsed by them.
