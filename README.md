# Dynamic Background

An animated background for JetBrains IDEs — a looping image drawn behind your editor
and tool windows, with your code still fully readable on top.

## What it does

- **Two kinds of source**: a `.gif`, or a folder of numbered frames (`jpg` / `png` / `bmp`).
  A frame folder skips GIF's 256-colour palette, so smooth gradients no longer band.
- **Whole window or code area only**: the image can sit behind every panel, or just behind
  the editor.
- **Adjustable opacity and frame rate.**
- **GIF trimmer**: `Tools → Trim GIF…` cuts a segment out of a GIF and exports either a
  frame folder or a new GIF, so a seamless loop can be assembled without external tools.
- **Cheap to run**: only the rectangle that actually changed is repainted, decoding runs on
  a prefetch thread and overlaps composition, and playback can pause while you type or when
  the window loses focus.

## Install

There is no prebuilt release; build it yourself.

```bash
./build.sh
```

That produces `dist/dynamic_background.zip`. Unzip it and drop the jar into your IDE's
plugin directory:

| OS | Path |
|---|---|
| Windows | `%APPDATA%\JetBrains\<Product><Version>\plugins\` |
| macOS | `~/Library/Application Support/JetBrains/<Product><Version>/plugins/` |
| Linux | `~/.local/share/JetBrains/<Product><Version>/plugins/` |

Restart the IDE, then open `Settings → Tools → Dynamic Background`.

## Building

`build.sh` compiles with the JDK that ships with the IDE (`jbr/bin/javac`). That is not
optional: the platform jars are compiled for a newer class-file version than a stock JDK
on `PATH` can read.

The script defaults to a Windows IntelliJ IDEA 2026.3.1 install. Override the target:

```bash
IDE="/path/to/IDE" bash build.sh
```

`plugin.xml` currently declares `since-build="263" until-build="263.*"`. Supporting another
IDE version means changing that range and recompiling against that version's `lib/`.

## Preparing a frame folder

A frame folder is the recommended source: no palette quantisation, smaller files than an
equivalent GIF, and every frame decodes independently.

Export one file per frame from any editor or with `ffmpeg`, named so that alphabetical order
matches playback order (`f000.jpg`, `f001.jpg`, …). The frame rate in the settings should
match the rate the frames were exported at — a 24 fps export played back at 24 fps runs at
real speed.

## Notes

- The background is painted by hooking the global `Graphics2D` transform and suppressing the
  theme's own background fills, so text, icons and borders stay untouched.
- Popups, notifications and tooltips are deliberately left opaque and are skipped entirely.
- Windows and dialogs that are separate OS windows are not covered: behind them is the
  desktop, not the main window.

## Licence

MIT — see [LICENSE](LICENSE).
