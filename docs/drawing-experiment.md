# Drawing experiment

**Question:** can JavaFX pan and zoom a design with 100,000 stitches at 60 frames per second, and how should we draw?

**Answer on Windows:** yes, with tiles (approach B). The Mac hasn't been measured yet. Its results come from the steps
in [install-mac.md](install-mac.md) and decide whether this holds.

## The approaches
- **A. Canvas.** Every frame draws all visible stitches as lines on a JavaFX `Canvas`.
- **B. Java2D tiles.** Background threads draw tiles of 512 x 512 pixels with Java2D. The canvas only shows them,
  through `PixelBuffer`. A zoom gesture stretches the tiles that exist, and sharp ones replace them when it stops.

## Results
Measured on 2026-12-26 with the packaged Windows app: Java 25.0.5, JavaFX 25.0.5, Direct3D, Ryzen 9 5950X, RTX 4090,
1400 x 900 window at 150% scale. The design has 100,000 stitches in 200 satin petals. Late means longer than one frame
at 60 frames per second, plus 1 ms.

**Normal frame pacing**, as a person sees it:

| Approach | Movement | Median | 95% under | Late frames |
|---|---|---|---|---|
| B. Tiles | Pan, whole design in view | 9.8 ms | 17.1 ms | 2.5% |
| B. Tiles | Pan, close up | 5.0 ms | 12.6 ms | 1.6% |
| B. Tiles | Zoom in and out | 4.4 ms | 9.7 ms | 0.2% |
| A. Canvas | Pan, whole design in view | 96.1 ms | 112.4 ms | 100% |
| A. Canvas | Pan, close up | 15.9 ms | 17.8 ms | 5.1% |
| A. Canvas | Zoom in and out | 16.3 ms | 96.3 ms | 38.5% |

**Without a frame limit**, which shows what a frame really costs:

| Approach | Movement | Median | 95% under |
|---|---|---|---|
| B. Tiles | Pan, whole design in view | 1.1 ms | 3.5 ms |
| B. Tiles | Pan, close up | 1.1 ms | 8.2 ms |
| B. Tiles | Zoom in and out | 1.1 ms | 5.1 ms |
| A. Canvas | Pan, whole design in view | 99.1 ms | 113.3 ms |
| A. Canvas | Pan, close up | 13.0 ms | 16.5 ms |
| A. Canvas | Zoom in and out | 17.0 ms | 92.6 ms |

After a zoom, B needed 79 to 104 ms until the whole picture was sharp again.

A was also tried with paths instead of single lines: one path per color, and one per 128 stitches. Both needed 0.25 to
8 seconds for a single frame.

## Recommendation
Use B. It meets the target with a lot of room, and A misses it in the most common view, the whole design. B also gives
the app, the thumbnails and the tests one shared renderer. Its price is a short blur while zooming and up to 1 MB of
memory per tile.

## Measured again with shaded threads
On 2026-12-26 the tiles got the renderer of the `render` module, which gives every stitch light and shade. The same PC
was less busy than during the first measurement, so the old version ran again too, in turns with the new one, both with
normal frame pacing on a 240 Hz screen. The design is the same, with 100,000 stitches.

| | Flat threads (commit `8542c61`), 2 runs | Shaded threads, 3 runs |
|---|---|---|
| Whole picture sharp after a zoom | 50 and 51 ms | 52, 57 and 63 ms |
| Median frame, all movements | 4.2 ms | 4.2 ms |
| 95% of frames under | 7.3 to 7.5 ms | 7.2 to 7.6 ms |
| Late frames | 0% | 0% |

Shading costs little extra, because the renderer goes from the last stitch to the first and skips every pixel
that is already covered. The 16 tiles of the whole design need about 200 ms of work on one thread, and 44 ms spread
over 30 threads.

**When threads are flat:** below 2.5 pixels per thread, which is 6.25 pixels per millimeter
(`PlanRenderer.SHADED_FROM_PX`). This was picked by looking at a satin, a fill and a running stitch in six colors. At
3 pixels every row of a fill is clear, at 2.5 it can still be read, and at 2 the rows turn into uneven dark lines.

## Measure again
```bash
./gradlew :app:packageApp
app/build/package/Stitchwren/Stitchwren.exe --measure
```

On a Mac, choose **File, Measure all**. For the numbers without a frame limit, set
`JAVA_TOOL_OPTIONS="-Dprism.vsync=false -Djavafx.animation.fullspeed=true"` first.
