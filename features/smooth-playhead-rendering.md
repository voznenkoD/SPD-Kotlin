## Feature: Smooth Playhead Rendering

### Summary
Make the waveform playhead animate smoothly at display refresh rate while keeping transport clicks
responsive, by separating the static waveform layer from the moving playhead and driving motion from
the frame clock instead of a 100 Hz polling loop. Adds Pause/resume and click-to-seek on the back of
the new playhead layer.

### Problem (current behaviour)
- `progress` is a `mutableStateOf` read in `WaveDetailsScreen`'s own scope, so each of the ~100
  writes/sec (`delay(10.milliseconds)`) invalidates the entire screen — knobs, buttons, identity row.
- `DisplayWaveformWithGrid` then redraws everything per frame: one `drawLine` per horizontal pixel
  (loop runs over `canvasWidth` in **pixels**, so ~2000 ops on a retina display at zoom 1.25), plus a
  fresh `Font`, `Paint` and `TextLine.make()` per grid label per frame — all to move one 2px line.
- Stop clicks queue behind that frame work. `SingleFilePlayer.play()` also does `AudioSystem.getClip()`
  + `clip.open()` on the UI thread, and `stop()` never calls `flush()`/`close()`, so every play/stop
  pair leaks a `Clip` with its line left open.
- With the compact panel docked *and* the Details window open, two `WaveDetailsScreen` instances each
  run their own 100 Hz loop against the same singleton player.

### Acceptance Criteria

**Rendering & smoothness**
- [ ] Static waveform + grid is rendered **once** per (wave file, zoom, canvas size, height) as a single
      decimated `Path`; the playhead is a separate thin element moved via `graphicsLayer { translationX }`.
- [ ] Per-frame cost of playhead motion is zero draw ops — no `Canvas` redraw and no `TextLine`/`Font`/
      `Paint` allocation in the per-frame path.
- [ ] A position change causes **no recomposition** of `WaveDetailsScreen`, its knobs, or its buttons —
      position is read through a deferred lambda/`State` inside the layer block, never passed as a value
      parameter. **Enforced by test, not inspection** (see Verification).
- [ ] Waveform geometry uses min/max peak decimation per pixel column, replacing the one-`drawLine`-per-
      pixel loop (also fixes the existing single-sample-per-column aliasing).
- [ ] Motion is vsync-paced via `withFrameNanos`; clip position is polled at ~10–20 Hz and intermediate
      frames interpolate from elapsed time, re-syncing on each poll so the playhead never drifts ahead of
      the audio.
- [ ] Smooth at any zoom level, in both compact and full views.

**Transport: Play / Pause / Stop**
- [ ] Three controls: **Play** (starts from the current position), **Pause** (freezes audio and playhead,
      retains position), **Stop** (halts and resets to start).
- [ ] **Stop resets the playhead to 0 — and so does natural end-of-wave**, making the two paths consistent
      (today manual stop leaves it where it was).
- [ ] Pause then Play resumes from the paused position, not from 0.
- [ ] Stop/Pause take visible effect within one frame (~16 ms) of the click.
- [ ] Play does not block the UI thread: clip creation/`open()` moves off the main dispatcher; no frame
      drop when Play is pressed.
- [ ] `SingleFilePlayer` releases clips (`flush()`/`close()`) so repeated play/stop cycles don't
      accumulate open lines.
- [ ] Only one playhead driver runs when the compact panel and the Details window are both visible —
      shared playback state, not one polling loop per screen instance.

**Click-to-seek**
- [ ] Clicking the waveform moves the playhead to that position; dragging scrubs.
- [ ] While playing, a seek jumps the audio to the new position and the interpolator re-syncs (no visual
      snap-back).
- [ ] Seeking coexists with the existing green/orange Start/End marker drags: a press within the marker
      hit-tolerance drags that marker, otherwise it seeks.
- [ ] Seek position maps correctly at all zoom levels inside the horizontal scroll container.

**Cleanup**
- [ ] Delete the unused renderers `ui/waveform/WaveformDisplay.kt` and
      `ui/waveform/WaveFormBitmapWithGridDisplay.kt` (neither is referenced anywhere).

**Regression**
- [ ] No change to Start/End marker rendering/behaviour, zoom (+/-), or the compact/full view split.

### Verification
- [ ] A recomposition-counter test (or frame-timing assertion) proves that advancing the playhead
      position does not recompose `WaveDetailsScreen`/`WaveParamKnobs`. Requires adding the Compose UI
      test dependency to the `desktopTest` source set — currently only `kotlin-test-junit` is present and
      the only existing tests are the audio ones under `audio/`.
- [ ] Pure, non-UI logic (position-to-fraction mapping, interpolation re-sync, peak decimation) is unit
      tested without a Compose harness.

### Affected Layers
- **Model:** none.
- **DeviceManager:** none.
- **ViewModel:** playback state (transport state + position) hoisted out of `WaveDetailsScreen`'s local
  `remember` into shared state so both view instances drive one playhead.
- **Components:** `WaveFormWithGridDisplay` split into static layer + playhead overlay + pointer-input
  layer; `SingleFilePlayer` gains pause/resume, seek, clip release and off-thread open.
- **Screen:** `WaveDetailsScreen` — transport row becomes Play/Pause/Stop; the `LaunchedEffect` polling
  loop is replaced by the frame-clock driver. Layout otherwise unchanged.
- **Navigation:** none.

### Mapping Reference
None — UI/playback only, no device parameters.

### Decisions (resolved)
1. **Render:** static vector `Path` layer drawn once + playhead moved by `graphicsLayer`, frame-clock
   driven. The cached-`ImageBitmap` alternative was rejected; its reference code is being deleted, so
   falling back to it later means writing it fresh.
2. **Transport:** full Play / Pause / Stop with resume-from-position.
3. **Stop position:** reset to start, for both manual stop and natural end.
4. **Seek:** in scope — click jumps, drag scrubs, marker drags take priority within tolerance.
5. **No-recomposition criterion is test-enforced**, accepting the new Compose UI test dependency.

### Notes for build
- Java Sound `Clip.stop()` retains `framePosition`, so Pause = `stop()` and resume = `start()`;
  Stop = `stop()` + `setFramePosition(0)`.
- Seeking a running clip may need `flush()` after `setFramePosition` to drop already-buffered audio, or
  the heard position lags the playhead.
- Respect `/ui-guidelines` for the new transport row: `Heights.button`, `ShapeDefault`,
  `ColorAccentOrange` / `ColorTextOnAccent`, uniform heights across the row.
