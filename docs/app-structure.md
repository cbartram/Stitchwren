# How the app is put together

Packages below `io.github.cbartram.stitchwren.app`:

* `model`: view models without JavaFX nodes. `DesignViewModel` is the open design: the design as read (name, file,
  reader warnings), the plan to show and to save, the selected block, and why the last file didn't open.
  `MachineViewModel` is the machine and the unit of length.
* `ui`: `MainWindow` puts together `LibraryArea`, `HoopArea`, `PropertiesArea` and `ThreadStripArea`. Each area watches
  the view models itself. `PropertiesArea` stacks `DesignFacts` and `RecolorSection`, which shows once it has content.
  A `MenuSource` brings its own File and View menu items, so `MainMenu` doesn't change for a new one.
* `hoop`: the hoop canvas without its nodes, so it is tested without a display. `HoopView` is the position and scale
  math, `HoopModel` what the canvas shows, `TileScheduler` which tiles to draw and keep, `HoopContent` the highlight.
  `HoopArea` paints them and reads the gestures.
* `window`: what the window remembers between starts.
* `library`: the library folders without JavaFX nodes. `LibraryViewModel` scans them, `ThumbnailLoader` gets the
  pictures and `ThumbnailCache` keeps them on disk.
* `settings`: `SettingsStore` keeps named groups of values in the settings folder. It does nothing for `--smoke`.

Where new features fit:

* Hoop canvas: `HoopArea` reads `planProperty` and `selectedBlockProperty`, keeps `drawnPlanProperty`, which `--smoke`
  waits for, and returns its zoom commands from `viewItems`. Another plan of the same design keeps the view.
* Library: `LibraryArea` shows the folders and a grid of cards, opens a design with `DesignViewModel.open` and keeps
  its folders in the `SettingsStore` that `MainWindow` has.
* Design facts: fill `DesignFacts`.
* Recolor: controls in `RecolorSection`, and a layer inside `DesignViewModel` that sets `planProperty`.
  `design().plan()` stays as read.
* Export: `Exporter` (a `MenuSource` and the button above the areas) opens `ExportDialog`, which shows
  `ExportViewModel`. It checks and encodes `planProperty` with `DesignFiles.prepare`, and only those bytes can be
  saved. `files` writes them through `Disk`, one step at a time, so tests can make each step fail. Saves run on a
  thread that isn't a daemon, and closing the app waits for it.
* Fixes: `DesignViewModel` keeps the applied fixes above the recolor layer and makes them again after every change of
  colors, so resetting colors never brings back a problem that was fixed. Opening a design forgets them.
