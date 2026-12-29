# Test Plan: Smooth Playhead Rendering

## Automated coverage (implemented)

Run with `./gradlew desktopTest`. 34 tests pass, 17 of them added by this feature.

### `audioplayer/PlaybackAnchorTest` — 7 tests
Pure position math, no audio device required.

| Test | Asserts |
|---|---|
| `playing extrapolates position from elapsed time` | 0.5 s of wall clock into a 1 s wave reports 0.5 |
| `paused position is frozen regardless of elapsed time` | Paused anchor ignores elapsed time entirely |
| `stopped reports its anchor position and does not advance` | Stopped stays at 0 |
| `position is clamped to the wave bounds` | Never below 0f or above 1f |
| `zero duration is safe` | No divide-by-zero for an unopened clip |
| `re-anchoring resyncs so extrapolation error cannot accumulate` | A fresh anchor overrides drifted extrapolation; error bounded by one poll interval |
| `position advances monotonically while playing` | 60 consecutive frame times never go backwards |

### `ui/waveform/WaveformGeometryTest` — 7 tests
| Test | Asserts |
|---|---|
| `peaks capture the extremes of each column` | min/max pairs per column are exact |
| `decimation does not miss a transient inside a column` | A single spike in 1000 samples survives 10-column decimation and appears exactly once — the regression the old one-sample-per-column renderer had |
| `peaks handle more columns than samples` | No `Float.MAX_VALUE` sentinels leak out |
| `empty samples produce a flat result` | Zero-filled, correct length |
| `path is empty for degenerate inputs` | Empty samples / zero width / zero height |
| `path stays within the drawing bounds` | Full-scale square wave stays inside 0..width, 0..height |
| `zoomed-in view draws a polyline through the samples` | Fewer samples than columns still spans the full width |

### `ui/waveform/PlayheadRecompositionTest` — 3 tests (Compose UI harness)
| Test | Asserts |
|---|---|
| `advancing the playhead does not recompose the waveform or knobs` | 60 position updates leave both composition counters unchanged |
| `changing zoom does recompose the waveform` | **Control** — proves the counters are sensitive, so the test above cannot pass because the renderer is inert |
| `playhead position is read during the layer phase, not composition` | The `positionFraction` lambda is re-invoked on position change, proving the layer consumes it |

> The counter must sit in the **same composition scope** as the call it measures. A wrapper taking
> `content: @Composable () -> Unit` puts the content in its own scope and silently counts nothing —
> the first draft of this test had that flaw and only the zoom control test exposed it. Keep the
> control test.

## Manual verification (requires audio hardware + a real device folder)

Not automatable here: Java Sound needs a real output line, and the frame clock needs a live window.

### Smoothness
1. Open a device folder, select a wave, press **Play**.
2. Playhead should sweep without visible stepping. Compare against the old build: the stutter was
   most obvious on long waves at zoom > 1.
3. Repeat at min and max zoom in the pop-out Details window, and in the docked compact panel.
4. Open the Details window **while** the compact panel is docked and play — both playheads should
   track together and stay smooth (previously each ran its own 100 Hz clip poll).

### Transport
5. **Play → Pause** — audio and playhead freeze within one frame; position retained.
6. **Pause → Play** — resumes from the paused position, not from 0.
7. **Play → Stop** — audio stops immediately, playhead returns to the start.
8. Let a wave play to its natural end — playhead also returns to the start (previously manual stop
   left it where it was while natural end reset it).
9. Button enablement: Play disabled while playing, Pause only while playing, Stop unless stopped.
10. Press Play on a long wave — no frame drop at the moment of the click (clip opens off the UI thread).
11. Play/stop 20+ times, then check for `LineUnavailableException` or rising memory — clips are now
    closed, previously each cycle leaked one.

### Seek
12. Click anywhere on the waveform while stopped — playhead jumps there.
13. Click while playing — audio jumps and continues from the new point with no snap-back.
14. Drag across the waveform — playhead scrubs with the pointer.
15. Seek at high zoom with the view scrolled right — the position must match where the pointer is,
    not be offset by the scroll.

### Regression
16. Zoom +/- still works and the static layer re-renders at the new width.
17. Switching to a different wave while playing stops playback (no playhead running under the wrong
    waveform).
18. Compact/full view split, Details button, and the knobs all behave as before.

## Known gaps
- **Start/End marker interaction is untestable** — the markers specified in
  `features/editable-wave-details.md` were never implemented, so there is nothing for seek to
  coexist with yet. When they are added, they must be stacked above the seek layer and consume
  their own gestures; add a test that a press within marker tolerance drags the marker instead of
  seeking.
- **Frame pacing is not asserted** — `withFrameNanos` cadence cannot be measured in the test harness.
  The recomposition tests cover the cost model; actual smoothness is manual step 2.
- **No test for clip release** — would need a real audio line. Manual step 11.
