## Feature: Import Compressed Audio

### Summary
Import MP3, AAC, AIFF, FLAC, ALAC and Ogg files as waves, converting them automatically to the device's
44.1 kHz / 16-bit WAV. AIFF already works. The other formats are currently rejected with a "not supported
yet" message or as an unsupported file type.

### Acceptance Criteria

**Formats**
- [ ] These files import successfully: `.mp3`, `.aac`, `.m4a` and `.mp4` (AAC or ALAC inside),
      `.aif`/`.aiff`/`.aifc`, `.flac`, `.ogg`/`.oga` (Vorbis).
- [ ] Both import routes accept them: "Import Wave…" and dropping a file on a pad.
- [ ] Any sample rate, bit depth or channel count is converted as it is today: 44.1 kHz, 16-bit, mono or
      stereo.
- [ ] Embedded tags and cover art don't break the import. Video tracks in `.mp4` are ignored.
- [ ] Existing WAV and AIFF imports give the same result as before.
- [ ] Opus is not supported: `.opus` files, and `.ogg` files containing Opus, are refused with a clear error.
- [ ] Dropping several files on a pad imports only the first supported one: one file per pad (unchanged).

**Sound accuracy**
- [ ] Silence added by MP3/AAC encoding is trimmed when the file declares it, so hits start on time and
      loops stay tight.
- [ ] Lossless files (16-bit, 44.1 kHz FLAC and ALAC) import bit-exact.

**Feedback and errors**
- [ ] The window stays responsive during conversion and shows a busy indicator. A second import can't start
      until the first finishes. Today, import runs on the UI thread.
- [ ] The existing notice reports what was converted, naming the actual codec, e.g. "ALAC to WAV" rather
      than "M4A to WAV".
- [ ] Corrupt, DRM-protected or audio-less files show a clear error and leave nothing on the device.
- [ ] Formats still not covered (e.g. WMA, Opus) keep the "not supported yet" message.

**Packaging**
- [ ] Works in the packaged macOS, Windows and Linux apps with nothing extra to install.

### Affected Layers
- **Model:** none
- **Audio:** FFmpeg-backed decoder registered in `AudioDecoders`; update `plannedExtensions` and the
  conversion note
- **DeviceManager:** keep the `importWave` rules, but run decoding off the UI thread
- **ViewModel:** `MainViewModel` gets an `isImporting` StateFlow used by both import routes
- **Components:** busy indicator; the file picker and drop filter already follow the decoder list
- **Screen:** `MainScreen` shows the busy state; layout unchanged
- **Build:** Bytedeco FFmpeg dependency (LGPL build, not the `-gpl` variant)
- **Navigation:** new screen needed? No

### Mapping Reference
None of the `Map_*.md` files apply. This extends `features/import-wave.md`.

### Decisions (resolved)
1. Decoder: FFmpeg through Bytedeco, accepting about 20–29 MB per platform.
2. Opus is out of scope.
3. One file per pad: a multi-file drop imports only the first supported file.
