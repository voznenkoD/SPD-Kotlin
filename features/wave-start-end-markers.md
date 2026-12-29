## Feature: Wave Start/End Markers

### Summary
Show the wave's Start and End as blue vertical markers on the waveform and play only the region
between them. The whole wave stays visible so the points can be adjusted.

### Acceptance Criteria

**Markers**
- [ ] Start and End appear as blue vertical lines at `value / totalSamples × width`, visually distinct
      from the red playhead.
- [ ] Markers can be dragged; knobs and markers edit the same values and stay in sync.
- [ ] Start and End cannot cross. Coinciding markers can be pulled apart again.
- [ ] A press on a marker (within 8 dp) drags it and does not seek; anywhere else still seeks.
- [ ] A point that is not set can be dragged in from its edge of the waveform.
- [ ] The cursor changes to a horizontal resize cursor over a draggable marker or edge.
- [ ] Markers don't move during playback. They update live when the Start/End knobs change or a marker is dragged.
- [ ] They are positioned correctly at every zoom level, in both the compact panel and the Details window.
- [ ] The full waveform is always drawn, never cropped to the region.
- [ ] A value of 0 means "not set": no marker is drawn, and that side uses the file's own start or end.

**Playback**
- [ ] Play begins at Start if it is non-zero, otherwise at the beginning of the file.
- [ ] Playback stops at End if it is non-zero, otherwise at the end of the file, with no audible overrun.
- [ ] Stop, or reaching End, returns the playhead to Start.
- [ ] Pause then Play resumes from the paused position.
- [ ] Playback always stays inside the region: clicking or scrubbing outside it snaps to the nearest
      region boundary.
- [ ] Changing Start or End during playback or pause does not affect the current playback. The new region
      applies only when playback is restarted (Play from stopped); resuming from pause keeps the old one.
- [ ] Invalid stored values (End beyond the file, or Start ≥ End) don't crash; the invalid point is
      treated as not set.

**Knobs**
- [ ] Start can be adjusted while End is 0. Today its maximum is `wave.end`, so it is locked at 0 in that
      case (`WaveParamKnobs.kt`).
- [ ] Setting Start while End is 0 leaves End at 0.

**Regression**
- [ ] Playhead movement still causes no recomposition or waveform redraw.
- [ ] Edits stay in memory until the explicit save.

### Affected Layers
- **Model:** no stored fields change; add a small, unit-tested helper that resolves the effective play region
- **DeviceManager:** none
- **ViewModel:** none; reuse the existing `onWaveChange` flow
- **Components:** `DisplayWaveformWithGrid` (marker layer), `WavePlayer` (region playback),
  `WaveParamKnobs` (Start range fix), theme (new blue colour)
- **Screen:** `WaveDetailsScreen` passes Start/End to the waveform and player; layout unchanged
- **Navigation:** new screen needed? No

### Mapping Reference
None of the `Map_*.md` files document wave Start/End.

### Decisions (resolved)
1. Markers are draggable as well as adjustable through the knobs (revised; first agreed as knobs only).
   They are blue, replacing the green/orange markers in `editable-wave-details.md`.
2. Playback, including seeking, always stays inside the Start–End region.
3. Start/End changes never apply to playback in progress, only on restart.
