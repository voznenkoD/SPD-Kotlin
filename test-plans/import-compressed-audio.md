## Test Plan: Import Compressed Audio

Covers `features/import-compressed-audio.md`.

### 1. Automated (`./gradlew desktopTest`)

- **`CompressedImportTest`** — encodes fixtures with the bundled FFmpeg and imports them back: every
  format and its codec name in the notice, bit-exact FLAC/ALAC/AIFF, encoder padding, other rates, depths
  and channel counts, tags/cover art/video, awkward file names, and refusal of Opus, damaged, DRM-marked
  and audio-less files.
- **`ImportWaveTest`** — edits made during a conversion are kept, a second import is refused, switching
  the device cancels, failures leave no files behind.
- **`AudioImportTest`** — existing WAV behaviour is unchanged.

### 2. Suggested additional checks (macOS)

- Encode a WAV with a hit at a known position using Apple's encoder and import it. The hit position and
  length must match the source: `afconvert -f m4af -d aac in.wav lc.m4a` and
  `afconvert -f m4af -d aach -b 64000 in.wav he.m4a`.

### 3. Manual (`./gradlew desktopRun`)

- **M1 menu import** — "Import Wave…" lists MP3, AAC, M4A, MP4, FLAC and Ogg files. Import one of each;
  the notice names the codec and the wave plays.
- **M2 pad drop** — drop an MP3 on a pad's main zone and a FLAC on a sub zone. Each is assigned.
- **M3 several files** — drop three files on one pad. Only the first supported one is imported.
- **M4 busy indicator** — import a long file. "Importing wave…" appears at the bottom, the window stays
  usable, and a second import is refused until the first finishes.
- **M5 screen change** — switch to Setup during a long import and back. The wave is in the list.
- **M6 refusals** — try an `.opus` file, a text file renamed to `.mp3`, and a protected `.m4p`/`.m4a`.
  Each shows a clear error and nothing is added.
- **M7 loop** — import a loop as MP3 and as M4A. Both loop without a gap at the start or end.
- **M8 device** — copy a converted wave to the SPD and play it there.

### 4. Packaging (once per OS)

- Build the installer on macOS, Windows and Linux, install it on a machine without FFmpeg, and import an
  MP3. The first import unpacks the converter to `~/.javacpp/cache`, so it takes slightly longer.
