# How the app is put together

Packages below `io.github.cbartram.stitchwren.app`. The package itself holds `Main`, `StitchwrenApp` and the runs
without a person, `SmokeRun` (`--smoke`) and `MeasureRun` (`--measure`).

* `model`: view models without JavaFX nodes. `DesignViewModel` is the open layout: what was opened (name, file),
  the document with the designs and what was changed, the plan to show and to save that is worked out from it (see
  [document-model.md](document-model.md)), the picked designs and the selected part, the name and the reader warnings
  of the layout, and why the last file didn't open. A `Placement` says where an added design goes. It also knows
  whether there are changes that weren't saved, and asks before they are lost. `DesignFactsViewModel` is the facts,
  the check and the list of parts (`LayoutFindings` words the findings for what is in the hoop, and names the designs
  that lie outside of the field), `ExportViewModel` the dialog "Save or send", and `MachineViewModel` the machine and the unit
  of length. `ProjectViewModel` saves the open design as a project and keeps the list of the last ones.
* `arrange`: arranging without JavaFX nodes. `Outlines` keeps the shape of each design and says where the designs are
  shown. `ArrangeViewModel` is the tab "Designs" and the arranging entries of the Edit menu: the rows, the numbers,
  which actions can do something and why not. Every change that it makes is one step. `TypedText` reads a typed
  number, with a comma or a point, and a typed unit counts over the unit of the app. `FreePlacement` puts an added
  design where there is room, and `DropRule` says whether a drop opens or adds.
* `ui`: `MainWindow` puts together `LibraryArea`, `HoopArea`, `PropertiesArea` and `Timeline`. Each area watches the
  view models itself. `PropertiesArea` is the panel on the right and only puts its tabs together. Each tab is a class
  of its own that is a `SideTab`: `DesignsTab` (the designs in sewing order, with `DesignList`, and the numbers and
  buttons of the picked ones), `ThreadsTab` (the list of parts, and below it what changes threads and their order) and
  `CheckTab` (findings with their fixes, facts, machine). `SideTabs` shows them, and the sign of a tab. `AddDesigns`
  is what adds to the layout, and `FileDrops` takes what is dragged over the window. A new tab is a new class and one
  more entry in the list in `PropertiesArea`. `EditMenu` is the Edit menu with undo and redo and what is done to the
  picked designs. `DesignViewModel` keeps the steps in `History`, see [document-model.md](document-model.md). A
  `MenuSource` brings its own File and View menu items, so `MainMenu` doesn't change for a new one. The timeline is
  never covered: in a short window the middle gives way. No area that scrolls lies inside of another one, and
  `MainWindowTest` checks it: the wheel then moves what is under the pointer and nothing around it.
* `arrange`: arranging designs without JavaFX nodes. `Outlines` keeps the shape of every design and publishes where
  they are, `Arranger` is what the mouse and the keys do, `Picking` which design a click means, `FrameBox` the frame
  and handles of a picked design, and `Announcement` what a screen reader hears. See "Arranging on the hoop".
* `hoop`: the hoop canvas without its nodes, so it is tested without a display. `HoopView` is the position and scale
  math, `HoopModel` what the canvas shows, `TileScheduler` which tiles to draw and keep, `HoopContent` the highlight.
  `WheelSettings` is what the person chose for the wheel, and `WheelGesture` what one scroll event does.
  `DragLayers` draws the pictures of a drag. `HoopArea` paints them and reads the gestures, with `DragOverlay` for
  the pictures and `FrameLayer` for the frames, handles and snap lines.
* `timeline`: `TimelineLayout`, the math of the timeline without JavaFX nodes: where each part lies, which part and
  stitch is at a place, and where the handle stands for a number of sewn stitches. `Contrast` picks black or white
  for a number on a thread.
* `watch`: watching how a design sews, without JavaFX nodes. `WatchViewModel` is the position, playing and what a key
  does, `SewOrder` the plan as the machine sews it, `Playback` where playing is after some time, and `SewnScheduler`
  draws the hoop part way through on threads of its own. See "Watch how it sews".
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

## Watch how it sews
The position is a number of stitches from 0 to all. At all of them, which is where every design opens, the window is
as without watching. Below it one line on the hoop says how much is shown, with **Show all**, and Escape does the same, in a text field once the field has nothing left to take back.
Where there is little room the words are shorter and the next thread is named at the right end of the timeline. Every
change of the plan or the document, undo and a drag of a design put the position back. Moving and zooming the view keep
it. The position only changes what is shown: saving, sending, printing, the checks and the facts read `planProperty`.

The words follow the picture: `shownProperty` of `WatchViewModel` is what the picture on the hoop holds, and the handle
follows `positionProperty`. When a picture can't be drawn, also for lack of memory, the whole design comes back and the
hoop says so.

The handle is on a `Rail` below the parts, so a click on a part still picks it. While only a part of the design is
shown, that click also goes to the start of the part. The part of the last sewn stitch is the
one below the handle. A drag with Shift moves one stitch for each pixel, and stays fine until the mouse
is released. With the keyboard on the rail the arrows step
by one stitch (with Shift by 100), Page Up and Page Down go to the end of the previous and the next part, Home and End
to the ends, and space plays and pauses. **View, Play or pause sewing** is Shortcut+Enter. Playing stops at the end,
and when the window is put away or hidden. It counts the time that passed, and stops for a second at each thread change
unless that is switched off in the menu of the speed. A screen reader hears the position when it stops or is stepped,
and while playing only the next thread at each change.

While something is watched, `SewnLayer` covers the tiles of the whole design with the blocks that `SewnScheduler`
draws with `SewnBlock` of the `render` module, with a ring at the needle. For the part that is being sewn it also marks
the last 20 trims with a cross and draws the last 20 jumps, also those after a trim, as thin dashed lines. More would
cover the design and take longer to paint. The highlight of a picked part
isn't shown then, because it changes what lies on top. The threads, the blocks and the kept pictures go when the whole
design is shown again. See [drawing-experiment.md](drawing-experiment.md) for why and how fast.

**View, Flat threads** draws the hoop, watched or not, with lines half as wide as a thread. It is kept in the settings
`view`. Thumbnails, the printed page and saved pictures don't change.

## Dialogs
Every file and folder dialog of the system, the printer, the dialogs of the app and quitting go through
`SystemDialogs.of(window)`. A test window gets `FakeDialogs`, and the real one refuses everything while tests run, so
that no test reaches the screen or a printer. `SystemDialogsTest` fires every menu entry.

## Words
One word for each thing, in everything a person reads:

| Word | What it is |
|---|---|
| design | one design in the hoop, from one file. A copy is a design of its own. What a file or the machine holds is also a design |
| layout | everything in the hoop: the designs, where they sit and their order. It is what is checked, saved, sent and printed |
| part | a stretch of the layout that is sewn with one thread, numbered in sewing order (in the code: block) |
| thread | the spool that goes on the machine, with its name and number |
| color | how a thread looks |
| timeline | the bar along the bottom with the parts in sewing order, and the handle below them |
| position | how many stitches are sewn in what the hoop shows (in the code; a person reads "Shows 1,234 of 9,900 stitches") |
| play | shows the design being sewn, stitch after stitch, forward or backward |
| Show all | the way back from a part of the design to the whole |
| flat threads | thin lines without light and shadow |
| add | puts a design into what is open |
| open | replaces what is open |
| duplicate | adds a design of the layout a second time (the undo step is named "Copy design") |
| take out | removes a design from the layout, never a file |
| thread change | where the machine stops for another thread |
| thread chart | the threads to choose from: Brother's, or one's own list |
| USB drive | what is plugged into the machine |
| Save or send… | opens the dialog that saves to a drive or a folder, and sends to the machine |
| project | the file that keeps a layout editable, ending in `.stitchwren`. See [project-format.md](project-format.md) |
| saved | a file was written, read back and compared. Never said of a transfer |
| accepted | the machine said that it took a design that was sent |

## Open and add
**Open** replaces what is open: it asks about unsaved changes, and the history starts again. **Add** puts design files
into what is open, as one step that can be undone, and asks nothing. A project can only be opened.

A design is added with the button "Add design…", the File menu, a card of the library (its + button, Shift+Enter, or
dragged onto the hoop) or files dropped onto the hoop. A drop elsewhere opens, and while the files are over the window
it says which of the two will happen. While a fix has fitted the plan into the field, adding, copying and taking out
take it back, and `DesignViewModel.keepPlaces` keeps the other designs where they are shown, in the same step.

Added designs are sewn in the order in which they were asked for. A layout holds at most as many designs as a project
keeps (`Document.MOST_OBJECTS`), which adding and copying say before it is reached.

A file that is opened is read again when a question was answered or the app wrote it since, so that what is shown is
what it holds. A yes to `mayDiscard` is the decision to close, and nothing that is still being read is shown after it.

The name of a layout with one design is its file. With several it is the first file and how many more there are, and
the suggested file name ends in "combined", so that saving doesn't lead onto an original. Saving over the file of any
of the designs asks first, and says that it is one.

## Arranging on the hoop

* A click picks the design under the pointer. Where several lie on each other, one with a stitch there comes first,
  and of those the one that is sewn last. Another click at the same place goes to the next one below. Shift, or Ctrl
  (Command on a Mac), adds and takes away.
* Only a picked design moves when it is dragged, and only after a few pixels. Every other drag moves the view, as do
  the middle button and a drag with the space bar held.
* One picked design has eight handles and a turning handle. Shift keeps a move straight and turns in steps of 15
  degrees, Alt resizes around the middle, and Ctrl (Command) turns off snapping. Escape gives up a drag.
* With the keyboard on the hoop, the arrows move picked designs by 1 mm, with Shift by 10 mm and with Alt by 0.1 mm.
  N and Page Down go to the next design, with Shift and with Page Up to the one before. Delete and Backspace take
  out, Escape picks nothing. With nothing picked the arrows move the view.
* The document doesn't change while a drag lasts or arrow keys are held. The end is one step of the history. During a
  mouse drag no key reaches a command, so nothing saves or sends the stitches from before the drag.
* The view fits itself only when a design is opened, the field changes or "Whole hoop" is chosen.

During a drag, `DragLayers` draws the dragged designs apart from those that stay, in sewing order of the designs, and
`DragOverlay` shows them until the tiles show the same. They differ from the tiles in this: parts that were put into another order to save thread changes are stacked design by design, designs that
alternate more than five times between moving and staying are stacked as below, moving and above, and a moving design
that is very large on screen is drawn with less detail.

A design that is added where there is no free room goes into the middle, and the tab "Designs" names it and what it
lies on until none of the designs that found no room lies on another one, or something else is done.

In the tab "Designs" nothing that can be clicked moves because a value was taken: the line about the size and the lines
below the buttons have their room. A button that is off keeps its place in the order of the keyboard and says why.
`ListAndRest` lets the list scroll by itself only while it and all below it fit, and else the tab scrolls as one.

A number that is typed and not confirmed is taken before anything acts on the layout: a button, a menu entry, the keys
of a menu, a drop and closing the window (`NumberField.takeTyped`). Undo and redo are about the typing itself.

## Changes that aren't saved
`DesignViewModel` asks before another design replaces the open one, and `MainWindow` before the window closes or the
app quits, when something would be lost. `unsavedProperty` says the same for the mark in the title. Designs that are
added while the question is open wait for the answer.

* A design that belongs to a project file loses nothing only when the file holds the document (`markSaved`). A save for
  the machine doesn't count. `ProjectViewModel` takes `markSaved` back when a save over the project file didn't succeed
  and the file no longer holds what it did.
* While a save runs, only what it writes counts as saved. Undoing to an earlier state and opening another design asks
  first, because the save may be replacing the file that holds that state.
* Without a project file a layout of two or more designs is always unsaved, because a file for the machine holds the
  stitches and can't bring back designs that can be moved one by one. The question has a line that says so, and "Save
  or send" says it after a save or a send. Undoing back to the opened design leaves nothing to lose.
* Without a project file, a layout of one design loses nothing when the plan is the one that was last saved for the machine, or the design as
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

* Timeline: `Timeline` reads `planProperty` and `selectedBlockProperty`, and picks with `select`. It gets the
  `WatchViewModel` from the hoop.
* Tab "Designs": `ArrangeViewModel.Panel` is everything it shows.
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
