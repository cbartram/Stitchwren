# Changelog

What each version of Stitchwren brings, newest first. The page of a release shows its part of this file.

<!-- Each entry is one line, however long, because a release page shows every line break.
     A version needs at least one of "What's new", "What's changed" and "What's fixed". "Good to know" is optional.
     Collect changes under "Unreleased", and give that heading the version and the date when it is released. -->

## Unreleased

## v0.5.1 (2026-12-29)

### What's fixed
- **False warnings about short stitches.** When you save several designs into one file and open that file again, the check no longer warns because of the lock stitches that the app added, as long as the design itself ends in at most three tiny stitches. With longer endings the warning can still show although nothing is wrong. It stays on purpose, because a real lump of stitches can break a needle.
- **Messages about saving** say only what the app knows. When a virus scanner holds a copy, the message says that it couldn't be checked yet, and no longer that it may be damaged. When a project changes while the app asks about it, the message says so.

### Good to know
- Nobody has sewn the lock stitches from v0.5.0 yet. Sew combined designs on scrap fabric first. Two short [sewing tests](https://github.com/cbartram/Stitchwren/tree/main/docs/sewing-tests) help to find out whether they hold.

## v0.5.0 (2026-12-29)

### What's new
- **Lock stitches.** When several designs lie in one hoop, or the app sews with fewer thread changes, thread ends appear where none were. Each of them is now held by four tiny stitches, back and forth along the thread that is there anyway.
- **Cuts between designs.** The file asks the machine to cut the thread before a jump of more than 3 mm between them.
- **A line in the tab Check** says how many ends were locked and how many cuts were added. A warning says when an end can't be locked, and what helps.
- **Two short [sewing tests](https://github.com/cbartram/Stitchwren/tree/main/docs/sewing-tests)** that show whether the ends hold and whether the machine cuts the thread.

### What's changed
- A project with several designs from an older version gets the lock stitches when you open it. A single design that you only open, move, turn or resize stays as it is.

### Good to know
- **Nobody has sewn the lock stitches yet.** They were only tested on the computer. Sew combined designs on scrap fabric first, pull gently at the ends, and feel for a bump.
- When you save several designs into one file and open that file again, the check may warn about short stitches although nothing is wrong ([#81](https://github.com/cbartram/Stitchwren/issues/81)).

## v0.4.1 (2026-12-29)

### What's changed
- The app asks again when a project changes on the disk while the question about replacing it is open.

### What's fixed
- When a save goes wrong, for example on a full drive, an incomplete copy is removed or named in the message.
- When a virus scanner or a cloud program holds a new file for a while, copies of the version before no longer pile up.
- The command `convert --fix` goes on until no fix is left. Before, it could leave a design outside of the field although moving it would have helped. In the app you apply fixes one by one, so nothing changes there.

## v0.4.0 (2026-12-29)

### What's new
- **Several designs in one hoop.** Add a design with **Add design…**, with the plus on a picture in the library, or by dropping a file on the hoop. Move, turn and resize designs with the mouse, the trackpad or the arrow keys, or type exact values in inches or millimeters. Line them up, space them out, copy them, fit them to the hoop, and choose which one is sewn first.
- **Fewer thread changes.** When parts with the same thread lie well apart, the app can sew them one after the other. It says how many changes that saves, and only does it when you switch it on.
- **Watch how it sews.** Play the design stitch by stitch, or drag the handle below the timeline. Flat threads show single stitches better.
- **Projects.** Save your work and go on later, with every design still movable.
- **Undo and redo** for every change.
- **Print a template** in real size, to find the right place on the fabric.

### What's changed
- **A calmer window.** Tabs for designs, threads and checks replace the long panel on the right, and a timeline that always fits the window replaces the strip of threads. In the **View** menu you choose whether the mouse wheel moves the design or zooms.
- With several designs in the hoop, the check names the one that lies outside of the field, and says how far.
- With several designs in the hoop, only a project counts as saved, because a file for the machine can't keep them apart.

### What's fixed
- When another program, such as one that syncs a cloud folder, replaced a file at the very moment it was saved, the app could delete it, and both versions were gone. Now it keeps both, or says when it could not, such as on a full drive.
- In a DST file, a trim at the very edge of the sewing field moved the hoop up to 0.2 mm outside of it, without a stitch. PES files never did.
- The message about a folder that can't be read is easier to read.

## v0.3.0 (2026-12-28)

### What's new
- **Send to the machine.** **Save or send…** can send a design to a Brother machine in your home network, beside saving to a USB drive or a folder. It was tried once with a Brother SE700, and the design arrived and sewed well. Other machines are untried, so use scrap fabric first.
- **Find my machine…** in the File menu looks for the machine when you click Search, and remembers it.
- The app has its own icon.

### Good to know
- **Please update when you save into a cloud folder.** This version can delete a file when the folder syncs at the very moment of a save. That is fixed in v0.4.0.

## v0.2.0 (2026-12-27)

### What's new
- **A library** that shows the designs in your folders as pictures, with a search by name.
- **The hoop** with shaded threads, to move and zoom until you see every single stitch.
- **Facts and checks.** Size, stitches, thread changes and sewing time, what would go wrong on the machine, and fixes for it.
- **Thread colors.** Change the thread of a part, match a whole design to a thread chart, or bring your own list.
- **Save to a USB drive** and eject it from the app. Each file is read back and compared.
- It opens PES and DST files.

### Good to know
- **Please update when you save into a cloud folder.** This version can delete a file when the folder syncs at the very moment of a save. That is fixed in v0.4.0.
