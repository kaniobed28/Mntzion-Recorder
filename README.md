# Mntzion Recorder

A Windows desktop video recorder built with Kotlin Multiplatform and Compose Multiplatform.
It records your screen, your camera, or both, together with **whatever the computer is playing** and your microphone.

## Using it

1. Open `Mntzion Recorder.exe` (see *Building* for where it is).
2. Pick **Screen**, **Screen + camera** or **Camera only**.
3. Check the sound meters. Play something: the *Computer sound* meter should move. Speak: the *Microphone* meter should move.
4. Press the red button, or `Ctrl+Shift+F9`. Press again to stop.

`Ctrl+Shift+F10` pauses and resumes. Both shortcuts work while the window is minimised.

Videos are saved as MP4 in `Videos\Mntzion Recorder` unless you choose another folder.

## Features

| Feature | How |
|---|---|
| Record one window or an area | *Record*: **Whole screen**, **Area** (drag a rectangle) or **One window** (followed even when covered) |
| Frame yourself first | **Camera preview**; in *Screen + camera* choose its corner, size and a rectangle or circle shape |
| Cleaner voice | **Remove background noise** (on by default) |
| Talk over a video or music | **Lower computer sound while I talk**. Use headphones, or the speakers will trigger it |
| Edit sound later | **Keep separate sound tracks** adds computer sound and voice as extra tracks beside the mix |
| Control without the main window | **Floating controls**: timer, meters, pause and stop, left out of the video |
| Tutorials | **Highlight mouse clicks** (yellow for left, blue for right; not in *One window* mode) |
| Cut the start and end | **Edit** on a recording, then **Save trimmed copy** |
| TikTok, Reels, Shorts | **Edit**, then **Export vertical video** (fill the frame, or show everything on a blurred background) |
| Tidy up | The **...** menu: show in folder, rename, delete (to the recycle bin) |

Editing never changes the original file.

Good to know:

- Computer sound is taken from the Windows **default output device**. If you plug in headphones, the recorder follows.
- With speakers, the microphone also hears the computer sound, which gives an echo. Use headphones, or turn the microphone off.
- Saving needs free space for a second copy of the recording. The recorder stops by itself before the drive fills up.
- If saving ever fails, the raw files stay in a `.parts` folder next to your videos.
- *One window* and floating controls need Windows 10 version 2004 or newer. Windows may draw a yellow frame
  around a window while it is recorded.
- The camera preview turns the camera on while the app is open in a camera mode. It can be switched off.

## Building

Needs JDK 17 and `ffmpeg.exe` (a build with `ddagrab` and `gfxcapture`, version 8 or later, for example from <https://www.gyan.dev/ffmpeg/builds/>).
Put it at `composeApp/resources/windows-x64/ffmpeg.exe`. It is not kept in git because of its size.

```powershell
.\gradlew.bat :composeApp:run                  # run from source
.\gradlew.bat :composeApp:desktopTest          # unit tests
.\gradlew.bat :composeApp:createDistributable  # standalone app, no Java needed
.\gradlew.bat :composeApp:packageMsi           # installer (downloads the WiX tools first)
```

The standalone app is written to `composeApp/build/compose/binaries/main/app/Mntzion Recorder/`.

`.\gradlew.bat :composeApp:selfTest` records a few seconds of the real screen while a window flashes and a quiet tone plays,
to check that sound is captured and in step with the picture.

FFmpeg builds that include x264 are licensed under the GPL. Keep that in mind before giving the packaged app to others.

## How it works

| Part | Where |
|---|---|
| Interface and shared logic | `composeApp/src/commonMain` |
| Computer sound and microphone (Windows WASAPI, loopback capture) | `desktopMain/.../audio` |
| Picture capture and saving (ffmpeg) | `desktopMain/.../video` |
| Shortcuts, saved settings, window handling, click highlight | `desktopMain/.../win` |

The screen is captured with Desktop Duplication and encoded on the graphics chip when a driver supports it
(NVIDIA, Intel Quick Sync or AMD), otherwise in software. Sound is written to WAV alongside, kept in step with the
system clock, and joined to the picture when you stop.

Only Windows is implemented. Another platform would need its own `Recorder` implementation; the interface is shared.
