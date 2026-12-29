## Test Plan: Wave Start/End Markers

Covers `features/wave-start-end-markers.md`.

### 1. Automated (`./gradlew desktopTest`)

- **`PlayRegionTest`** — 0 = not set, invalid points ignored, snapping to region boundaries, knob
  ordering, Start adjustable while End is 0, End clearable, undecodable file leaves values untouched.
- **`PlaybackAnchorTest`** — the playhead never extrapolates past the region end.
- **`WaveMarkersTest`** — markers are drawn at the right position, follow edits, disappear when unset;
  dragging moves the right marker without seeking, unset points can be pulled in from the edges.
- **`PlayheadRecompositionTest`** — playback still recomposes neither the waveform nor the knobs.

### 2. Suggested additional tests

- **`WavePlayer` region playback** — needs a real audio output line, so it is not in the suite. With a
  silent 2 s WAV and region 25–75 %: Play starts at 0.25 and stops after about 1 s with the playhead at
  0.25; `seekTo(0f)` returns 0.25 and `seekTo(1f)` about 0.75; pausing, then calling `play` with a
  different region, resumes the original one.

### 3. Manual (`./gradlew desktopRun`)

- **M1 markers** — select a wave with Start and End set. Two blue lines with carets pointing into the
  region appear; the whole waveform stays visible. Check the docked panel and the Details window.
- **M2 zoom** — press +/- in Details. Markers stay on the same part of the waveform.
- **M3 knobs** — turn Start/End. The matching marker follows.
- **M3a drag** — drag each marker: the knob value follows, the playhead does not seek, and the markers
  cannot cross. Repeat zoomed in and scrolled. The cursor changes over a marker.
- **M3b drag from the edge** — with Start and End at 0, drag in from the left and right edges.
- **M4 unset** — type 0 into Start and End. Both markers disappear and Play covers the whole file.
- **M5 imported wave** — import a wave (Start = End = 0). Start can be raised; End stays 0.
- **M6 playback** — Play starts at Start and stops at End with nothing audible after it; the playhead
  returns to Start. Stop does the same.
- **M7 seek** — while playing, click left of Start and right of End. Playback snaps to the boundary.
- **M8 edit while playing or paused** — change both points by knob and by dragging. Markers move but the current playback keeps
  its original region, also after Pause then Play. Stop and Play uses the new region.
- **M9 save** — edits reach the device files only after an explicit save.
