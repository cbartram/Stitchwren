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

## Watching how it sews
The renderer goes from the last stitch to the first, so a picture up to stitch n can't be made from the picture up to
n + 1, and tiles of 512 pixels would all be drawn again at every step. Pictures of whole parts don't help when one
part holds most of the design. So `SewnBlock` cuts the view into blocks of 128 pixels. Each block lists the lines that
touch it and keeps the picture of its first 256, 512 and so on of them, without the fabric. A step then draws at most
256 lines on top of a kept picture, and only in the blocks that the step touches, whatever the direction and the
length of the step. Kept pictures are limited to 192 MB, and go when the whole design is shown again. The picture is
drawn beside the thread of the window, and the newest position wins, so a slow computer shows fewer pictures and the
window keeps its frame rate.

Measured on 2026-12-29 without a window, on a Ryzen 9 5950X, with 100,000 stitches on 2880 x 1800 pixels
(1440 x 900 at 200%). 16 pixels per millimeter is the whole design in view, 60 is close up. Each row is 120 steps:
100 stitches forward or backward, anywhere in the design, or 55 stitches as very fast playing does in a frame. Times
are medians, with 95% under the second number.

| 30 threads | Forward | Backward | Anywhere | Playing | Kept |
|---|---|---|---|---|---|
| 16 px/mm | 1.1 / 1.9 ms | 1.0 / 1.5 ms | 3.4 / 7.4 ms | 0.8 / 1.5 ms | 40 MB |
| 16 px/mm, flat | 0.7 / 1.1 ms | 0.7 / 1.1 ms | 2.8 / 3.7 ms | 0.7 / 1.1 ms | 40 MB |
| 60 px/mm | 0.1 / 2.3 ms | 0.1 / 2.7 ms | 7.2 / 15.4 ms | 0.2 / 2.7 ms | 20 MB |
| 60 px/mm, flat | 0.1 / 1.4 ms | 0.1 / 1.6 ms | 4.9 / 10.2 ms | 0.2 / 1.8 ms | 20 MB |

| 4 threads | Forward | Backward | Anywhere | Playing |
|---|---|---|---|---|
| 16 px/mm | 0.9 / 1.4 ms | 0.9 / 1.4 ms | 16.8 / 22.7 ms | 0.8 / 1.6 ms |
| 60 px/mm | 0.1 / 3.2 ms | 0.1 / 4.5 ms | 41 / 80 ms | 0.1 / 2.9 ms |

The first picture after a zoom or after watching begins took 37 to 351 ms. The times leave out what JavaFX needs to
put the blocks on screen, which `--measure` shows. To measure again:

```bash
STITCHWREN_MEASURE=1 ./gradlew :app:test --tests '*SewnMeasurementTest' --rerun -i
```

## In the app

`--measure` in the packaged app on 2026-12-29, with a design of 100,000 stitches and a second one beside it for the
drags. Windows 11, 32 processors, an RTX 4090 and a screen of 240 Hz at 150 %. Other programs kept the processors at 25
to 78 % meanwhile, so an idle computer is faster. A screen of 60 Hz needs a frame every 16.7 ms.

| Movement | 1400 x 900: frames a second, median / 95% under | Maximized: the same |
|---|---|---|
| Move the view, whole hoop | 240, 4.1 / 7.0 ms | 235, 4.2 / 7.0 ms |
| Zoom in and out | 240, 4.1 / 7.0 ms | 221, 4.3 / 8.0 ms |
| Drag a design | 165, 4.5 / 16.0 ms | 238, 4.1 / 7.0 ms |
| Turn a design | 189, 4.3 / 15.2 ms | 199, 4.7 / 8.9 ms |
| Resize a design | 239, 4.1 / 7.1 ms | 231, 4.2 / 6.9 ms |
| Drag the handle of the timeline | 203, 4.6 / 7.8 ms | 114, 8.0 / 15.7 ms |
| Jump to anywhere on the timeline | 150, 6.7 / 10.7 ms | 89, 12.6 / 16.7 ms |
| Play very fast | 172, 4.5 / 16.1 ms | 116, 7.4 / 16.2 ms |

Nobody has measured it on a Mac yet.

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
