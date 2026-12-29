# How the app is put together

Packages below `io.github.cbartram.stitchwren.app`. The package itself holds `Main`, `StitchwrenApp` and the runs
without a person, `SmokeRun` (`--smoke`) and `MeasureRun` (`--measure`).

* `model`: view models without JavaFX nodes. `DesignViewModel` is the open design: the design as read (name, file,
  reader warnings), the document with what was changed, the plan to show and to save that is worked out from it (see
  [document-model.md](document-model.md)), the selected part, and why the last file didn't open. It also knows
  whether there are changes that weren't saved, and asks before they are lost. `DesignFactsViewModel` is the facts,
  the check and the list of parts, `ExportViewModel` the dialog "Save or send", and `MachineViewModel` the machine and the unit
  of length. `ProjectViewModel` saves the open design as a project and keeps the list of the last ones.
* `ui`: `MainWindow` puts together `LibraryArea`, `HoopArea`, `PropertiesArea` and `Timeline`. Each area watches
  the view models itself. `PropertiesArea` is the panel on the right and only puts its tabs together. Each tab is a
  class of its own that is a `SideTab`: `ThreadsTab` (the list of parts, and below it what changes threads and their
  order) and `CheckTab` (findings with their fixes, facts, machine). `SideTabs` shows them, and the sign of a tab.
  A new tab is a new class and one more entry in the list in `PropertiesArea`.
  `EditMenu` is the Edit menu with undo and redo. `DesignViewModel` keeps the steps in `History`, see
  [document-model.md](document-model.md).
  A `MenuSource` brings its own File and View menu items, so `MainMenu` doesn't change for a new one. The timeline is
  never covered: in a short window the middle gives way. No area that scrolls lies inside of another one, and
  `MainWindowTest` checks it: the wheel then moves what is under the pointer and nothing around it.
* `hoop`: the hoop canvas without its nodes, so it is tested without a display. `HoopView` is the position and scale
  math, `HoopModel` what the canvas shows, `TileScheduler` which tiles to draw and keep, `HoopContent` the highlight.
  `WheelSettings` is what the person chose for the wheel, and `WheelGesture` what one scroll event does.
  `HoopArea` paints them and reads the gestures.
* `timeline`: `TimelineLayout`, the math of the timeline without JavaFX nodes: where each part lies, and which part
  and stitch is at a place. `Contrast` picks black or white for a number on a thread.
* `print`: the printed template without JavaFX nodes. `TemplateLayout` places everything on the page,
  `TemplatePicture` draws the design, `PrintViewModel` is the dialog, and `PrintDevice` is what talks to printers.
* `window`: what the window remembers between starts.
* `library`: the library folders without JavaFX nodes. `LibraryViewModel` scans them, `ThumbnailLoader` gets the
  pictures and `ThumbnailCache` keeps them on disk.
* `settings`: `SettingsStore` keeps named groups of values in the settings folder. It does nothing for `--smoke`.
* `recolor`: changes of thread on top of the design as read (`Recolor`), thread charts, matching to them and the
  import of one's own threads from a CSV file.
* `usb`: finds the USB drives of a Mac or a Windows computer and ejects them. `VolumeWatcher` lists them again and
  again while the dialog "Save or send" is open.

## Words
One word for each thing, in everything a person reads:

| Word | What it is |
|---|---|
| design | what is sewn. A file is the design on a disk |
| part | a stretch of the design that is sewn with one thread, numbered in sewing order (in the code: block) |
| thread | the spool that goes on the machine, with its name and number |
| color | how a thread looks |
| timeline | the bar along the bottom with the parts in sewing order |
| thread change | where the machine stops for another thread |
| thread chart | the threads to choose from: Brother's, or one's own list |
| USB drive | what is plugged into the machine |
| Save or send… | opens the dialog that saves to a drive or a folder, and sends to the machine |
| project | the file that keeps a design editable, ending in `.stitchwren`. See [project-format.md](project-format.md) |
| saved | a file was written, read back and compared. Never said of a transfer |
| accepted | the machine said that it took a design that was sent |

## Changes that aren't saved
`DesignViewModel` asks before another design replaces the open one, and `MainWindow` before the window closes or the
app quits, when something would be lost. `unsavedProperty` says the same for the mark in the title.

* A design that belongs to a project file loses nothing only when the file holds the document (`markSaved`). A save for
  the machine doesn't count. `ProjectViewModel` takes `markSaved` back when a save over the project file didn't succeed
  and the file no longer holds what it did.
* Without a project file nothing is lost when the plan is the one that was last saved for the machine, or the design as
  read while the opened file still holds that. `ExportViewModel` tells it about each save that succeeded, and never
  about a send. Once a save replaced the opened file, only the last save counts. A DST file holds no colors, so a DST
  save counts for applied fixes and not for changed threads.

## Print a template
`TemplatePrinting` (a `MenuSource`) opens `PrintDialog`. `PageNodes` turns a page of `TemplateLayout` into JavaFX
nodes, and the preview and the printer get the same ones. A test never prints: it gives `PrintViewModel` a fake
`PrintDevice`, and `SystemPrintDevice` is the only real one.

What the real size rests on, read in the source of JavaFX 25.0.5:

* `PrinterJob.printPage` doesn't scale. One unit of the node is one point (1/72 inch), counted from the top left corner
  of the printable area, and what reaches over the area is cut off. The resolution of the job only says how finely the
  printer draws.
* The layout uses `MarginType.EQUAL`, so all four margins are the largest hardware margin. JavaFX takes the corner of a
  sideways page from the opposite margins, which only matters when they differ.
* A picture is drawn with its place cut to whole units. So the `ImageView` keeps the size of its picture in pixels, and
  a `Scale` transform makes it small. Don't use `setFitWidth` on a printed picture.
* Text is printed with the Java2D font of the same name. The source suggests that the font of the system isn't found that way on a Mac, so the
  page uses Arial.
* With `java.awt.headless=true`, `showPrintDialog` returns true **without showing a dialog**, and the job would go to
  the default printer. The app therefore doesn't set it, and refuses to print in that mode.
* The dialog of the system only opens after Enter was let go, because its default button prints.

* `printPage` puts the page into a scene of its own, which gets the style of the app. Every color on the page is set
  in `PageNodes`, or the text would be white in the dark theme. `PageNodesTest` draws a page that way and measures it.
* The dialog of the system gets no owner on a Mac, because cancelling it would beep and take the focus (JDK-8293110).
  When it fails, `showPrintDialog` returns false as for a cancel, so the window says "Nothing was printed."
* `--smoke` starts AWT beside JavaFX after the design is drawn, which only a Mac can prove for a Mac.

The printable area is only known after a printer is picked. The preview counts with half an inch of margin, and the page
is laid out again for what was picked in the dialog of the system. Nothing is printed when the design doesn't fit,
or when the outline of the sewing field fits one page and not the other. The new page is then shown first.

Where new features fit:

* Timeline: `Timeline` reads `planProperty` and `selectedBlockProperty`, and picks with `select`.
* Hoop canvas: `HoopArea` reads `planProperty` and `selectedBlockProperty`, keeps `drawnPlanProperty`, which `--smoke`
  waits for, and returns its zoom commands from `viewItems`. Another plan of the same design keeps the view.
* Library: `LibraryArea` shows the folders (behind one button) and a grid of cards, opens a design with `DesignViewModel.open` and keeps
  its folders in the `SettingsStore` that `MainWindow` has.
* Design facts: fill `DesignFacts`, which the tabs take their pieces from.
* Recolor: controls in `RecolorSection`, and changed threads in the document of `DesignViewModel`.
  `design().plan()` stays as read.
* Export: `Exporter` (a `MenuSource` and the button above the areas) opens `ExportDialog`, which shows
  `ExportViewModel`. It checks and encodes `planProperty` with `DesignFiles.prepare`, and only those bytes can be
  saved. `files` writes them through `Disk`, one step at a time, so tests can make each step fail. Saves and
  ejects run on one thread that isn't a daemon, and closing the app waits for both. Every way out asks
  `ExportViewModel.mayLeave`, which says no while one of them runs. One that takes longer than two minutes can be
  given up on in the dialog, and the program then halts without waiting.
* Fixes: the document keeps the applied fixes above the changed threads, and the chain makes them again after every
  change, so resetting threads never brings back a problem that was fixed. Opening a design forgets them.

## Send to the machine
The dialog offers the remembered machine as one more place, and chooses it when it opens and there is no drive.
Nothing is contacted until the person clicks **Send**. A held Enter presses nothing twice (`HeldEnter`), and on a Mac
the menu item "Find my machine" goes the way of the dialog's button while the dialog is open.

* The machine gets the same checked PES bytes as a drive. DST is not offered for it, because it holds no colors.
* `ExportViewModel.Wireless` holds what sending needs: `RememberedMachines`, a `MachineSending` (the app passes
  `MachineSender::send`, tests a fake) and an executor of virtual threads.
* `MachineTransfer` is one send. It can be cancelled until the client asks `SendProgress.mayUpload`, by interrupting
  the virtual thread, which closes the connection that it waits on. That question is the one step from asking to
  sending: a cancel before it is honored, and after it a cancel does nothing. Every wait in `wifi` has a limit, so a send ends by itself, and the app
  doesn't close before.
* A design that was accepted, or may have arrived, is remembered until the app closes. **Send** is off for it on that
  machine until the person asks to send it again, also under another name. The message of a send that nobody knows the
  end of stays, also when the dialog is opened again for that design.
* `MachineText` holds the words about sending, among them where to find a design on the machine. That the machine gives
  it another name was seen on an SE700. Where to look, the name `32770.PES` and that it may be gone after switching off
  are reports of other projects. `README.md` and `docs/install-mac.md` say the same, and `docs/machine-wifi.md` lists
  what is confirmed.
  `FailureText` turns every `Failure` into plain words, and nothing from `wifi` is shown as it is.

## Find my machine
`FindMachineViewModel` and `FindMachineDialog` search when the person clicks, and never by themselves. The network
itself is in the package `wifi.search`:

* `SearchPlan` picks the addresses: the /24 around each private IPv4 address of the computer, or less when the network
  is smaller. It leaves out loopback, point to point and VPN interfaces, and searches at most four networks, the one of the default route first.
* `MachineSearch` connects to port 443 of each address, 64 at a time with 0.6 s each. What answers is asked for
  `/info` once. The whole search ends after 30 s. Interrupting its thread closes every connection.
* `RememberedMachine` is the picked machine: serial number, certificate, address, name, model and sewing field. It is
  kept in `machine.properties` in the settings folder, which `RememberedMachines` reads and writes.
* `MachineSender` is the only way the app sends a design. The device at the remembered address has to show the
  remembered certificate and give the remembered serial number. `ModuleRulesTest` keeps the app from using
  `MachineClient.send`.

A machine that moved is updated as soon as its serial number and certificate both match, and only while no second
device gives that serial number. With another certificate the
person picks it again. A machine without a serial number is known by certificate and model at its one address.

The Mac package takes `app/src/mac/resources/Info.plist`, the template of `jpackage` in JDK 25 with
`NSLocalNetworkUsageDescription` added. Compare it with the template after a change of the JDK.
