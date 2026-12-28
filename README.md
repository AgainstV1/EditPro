<img src="docs/icon.svg" width="96" alt="EditPro">

# EditPro

![build](https://img.shields.io/github/actions/workflow/status/AgainstV1/EditPro/build.yml?branch=main&label=build)
![license](https://img.shields.io/github/license/AgainstV1/EditPro)
![android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![release](https://img.shields.io/github/v/release/AgainstV1/EditPro)

**A video editor for Android tablets that works like a desktop editor — with a keyboard and a mouse.**

Most phone editors assume a thumb. EditPro assumes a desk: a real timeline, right-click menus,
single-key shortcuts, and a preview that keeps up.

---

## Install

1. Open **[Releases](../../releases/latest)** and download `EditPro-fast.apk`.
2. Tap it on your tablet. Android will ask to allow installs from this source — say yes.
3. Done.

To update later, download the new APK and tap it. It installs straight over the old one — no
uninstalling, no losing projects.

**Needs:** Android 8.0 or newer. Best on a tablet in landscape with a keyboard and mouse.

---

## What it does

**Cutting**
- Import video, photos and music from your device
- Trim, split, ripple delete, slip and roll
- Drag clips along three tracks — video, text, audio
- Speed control, undo and redo with named history

**Motion**
- Keyframes for position, scale, rotation and opacity
- A curve editor, so movement can start fast and settle slowly
- Ready-made presets — Ken Burns, slow zoom, drift, fades, lower thirds

**Transitions**
- 14 clean transitions — dissolves, fades, slides, wipes, a push and a zoom
- Drag one onto a cut, or apply a preset to a single clip

**Text and titles**
- Titles, lower thirds, chapter cards and captions
- Custom fonts — drop in your own `.ttf` files

**Sound**
- Music and voice tracks with volume keyframes
- Duck the music under speech automatically
- Match loudness so your video isn't quiet on one platform and loud on another

**Look**
- Colour grading with a live waveform and histogram
- 13 ready looks, plus brightness, contrast, saturation and more
- A before/after wipe to check your grade

**Export**
- 480p, 720p, 1080p or 2K — up to 60 fps
- Saves straight to your Photos app

---

## Made to be quick

- **Keyboard first.** `S` splits, `Space` plays, `Ctrl+Z` undoes, `Ctrl+R` changes speed. Press `?` for the full list.
- **Mouse friendly.** Right-click a clip for its menu, scroll to move the timeline, `Ctrl`+scroll to zoom.
- **Touch still works.** Tap, drag, long-press — the same actions, no keyboard needed.

---

## MotionPro

EditPro has a companion app, **[MotionPro](../../../MotionPro)** — a small studio for building your
own transitions and effects. Design one there, hit **Send to EditPro**, and it shows up in your
editor. Both apps are free and open source.

---

## AI

Four small models run **directly inside EditPro** — no Termux or external server setup required. Inference stays 100% on the device.

| Model | In EditPro |
| --- | --- |
| [BlazeFace](https://github.com/google-ai-edge/mediapipe) (MediaPipe `.tflite`) | finds faces — **Centre on face** |
| [U²-Net Small (`u2netp`)](https://github.com/xuebinqin/U-2-Net) (ONNX Runtime `.onnx`) | cuts the subject out — **Remove background** |
| [Whisper](https://github.com/ggml-org/whisper.cpp) (prebuilt `whisper.cpp` AAR `.bin`) | speech to subtitles — **Transcribe to captions** |
| Audio Denoise (built-in STFT Wiener + ONNX validation) | cleans up the audio — **Denoise audio** |

Open **Effects → Local AI** to see the status light (**green** ready, **yellow** loading, **red** off / no models) and tap **Browse** to scan Hugging Face and GitHub for compatible models with their file sizes. Downloaded models are stored in app-private storage (no extra permissions needed), load automatically on launch, and unload when EditPro is swiped away from recents.

---

## Built with

Kotlin and Jetpack Compose, rendering on the GPU and exporting through Android's own video encoder.
No ads, no tracking. Network access is HTTPS-only and used solely when you browse or download optional AI models from Hugging Face or GitHub.

## Licence

MIT — see [LICENSE](LICENSE).
