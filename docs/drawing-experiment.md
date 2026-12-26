# Drawing experiment

**Question:** can JavaFX pan and zoom a design with 100,000 stitches at 60 frames per second, and how should we draw?

**Answer on Windows:** yes, with tiles (approach B). The Mac hasn't been measured yet. Its results come from the steps
in [install-mac.md](install-mac.md) and decide whether this holds.

The hoop canvas of the app is now approach B, and the experiment's own code (`app/.../drawlab`, `--drawlab` and
approach A) is gone. The last commit that has it is `97d633c`.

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

## The hoop canvas
Each tile is shown by an `ImageView` of its own. A `Canvas` draws at the next whole screen scale and shrinks the
result, which blurred the picture at 125, 150 and 175%. Compared pixel by pixel with one picture from `PlanRenderer`,
the tiles match exactly at 100, 125, 150 and 200%, and at 175% apart from one column that the edge of the side panel
covers.

**Frame times**, measured twice on 2026-12-26 with `--measure` and the packaged Windows app at 150% scale on a 240 Hz
screen, with 100,000 stitches and shaded threads. Other programs used about 40% of the processors. The canvas has
874 x 751 pixels in the normal window and 2048 x 1258 in the maximized one, before scaling.

| Window | Movement | Median | 95% under | Late frames |
|---|---|---|---|---|
| 1400 x 900 | Pan, whole hoop in view | 4.2 to 4.3 ms | 8.7 to 10.9 ms | 0% |
| 1400 x 900 | Pan, close up | 4.1 to 4.2 ms | 7.1 to 8.3 ms | 0 to 0.1% |
| 1400 x 900 | Zoom in and out | 4.1 to 4.2 ms | 7.3 to 10.6 ms | 0% |
| Maximized | Pan, whole hoop in view | 4.2 ms | 7.3 to 11.4 ms | 0% |
| Maximized | Pan, close up | 4.1 to 4.2 ms | 7.2 to 8.5 ms | 0 to 0.2% |
| Maximized | Zoom in and out | 4.2 ms | 7.2 to 8.2 ms | 0% |

After a zoom the picture is sharp again within 50 ms, and within 96 to 113 ms in the maximized window. The Mac isn't
measured yet.

## Real size
**View, Real size** takes `Screen.getDpi()` / 25.4 as the logical pixels per millimeter. What that value is was read in
the source of JavaFX 25.0.5, not measured with a ruler:

- **Mac:** `GlassScreen.m` divides the size of the screen in points (`CGDisplayBounds`) by its size in millimeters
  (`CGDisplayScreenSize`). `NSDeviceResolution`, which always says 72, isn't used. So the value is points per inch, and
  a point is what JavaFX calls a pixel. A screen that reports no size counts as 72.
- **Windows:** `GlassScreen.cpp` takes the raw DPI that the monitor reports, divided by the display scaling. Where the
  monitor reports a wrong size, real size is wrong by the same share.

A value outside 50 to 600 counts as 96. **A person has to check it:** choose Real size and hold a ruler to the square
around the hoop, which is 100 mm on each side.

## Measure again
```bash
./gradlew :app:packageApp
app/build/package/Stitchwren/Stitchwren.exe --measure > measure.txt
```

The app opens a design with 100,000 stitches, moves it by itself in a 1400 x 900 window and then maximized, prints the
frame times and exits. A design file named after `--measure` is measured instead. On a Mac, see
[install-mac.md](install-mac.md). For the numbers without a frame limit, set
`JAVA_TOOL_OPTIONS="-Dprism.vsync=false -Djavafx.animation.fullspeed=true"` first.
