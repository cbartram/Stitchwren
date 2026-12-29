# Project files

A project keeps the work on a design so that it can go on later with everything editable. A PES file holds only
stitches. The file name ends in `.stitchwren`. This describes schema version 1.

## The container

A ZIP file in the usual form: entries stored or deflated, names in UTF-8, no password, no ZIP64, one disk.

| Entry | What it is | Required | Largest, unpacked |
|---|---|---|---|
| `document.json` | what was made, see below. Written first | yes | 8 MB |
| `sources/<number>.pes` or `.dst` | each imported file, byte for byte as it was read | every one that is named | 64 MB each |
| `preview.png` | a picture of the design, a PNG of 256 by 256 pixels | no | 4 MB |

The number of a source is the id of the first object that uses it. Objects whose files have the same bytes and format
share one entry.

A MB is 1,048,576 bytes. The ZIP is at most 64 MB, has at most 600 entries and unpacks to at most 128 MB together.

The central directory says what is in the file. The first entry starts at byte 0, each next one starts where the one
before it ends (after its data descriptor, if it has one), and the directory follows the last. The entry in front of
the data agrees with the directory in name, method, flags, checksum and sizes, in the header or in the descriptor.
Names, sizes and checksums are checked when an entry is unpacked.

Stitches are not written. A reader reads each source again with the codec of its format (see
[file-formats.md](file-formats.md)) and works out the stitches from the objects and fixes (see
[document-model.md](document-model.md)). The warnings of that reading are not written either.

## document.json

UTF-8 without a byte order mark. A reader refuses any other encoding and bytes that aren't valid UTF-8. The writer
escapes every character outside of ASCII as `\uXXXX`, so every character of a name comes back, and ends its lines
with a line feed on every system.

```json
{
  "format": "stitchwren-project",
  "schemaVersion": 1,
  "lastId": 1,
  "fewerThreadChanges": true,
  "objects": [
    {
      "type": "importedDesign",
      "id": 1,
      "name": "rose.pes",
      "format": "pes",
      "source": "sources/1.pes",
      "transform": {"xMicrons": 1500, "yMicrons": 0, "milliDegrees": 90000, "mirrored": false, "scale": 1.0},
      "threads": {"0": {"color": "#12AB0F", "brand": "Brother", "code": "001", "name": "White"}}
    }
  ],
  "fixes": [{"type": "fitInField", "widthMm": 100.0, "heightMm": 100.0, "shrinks": false}]
}
```

Every field shown is required, apart from `fewerThreadChanges`. `objects`, `fixes` and `threads` may be empty. Text such as `brand` may be empty,
`name` of an object may not.

| Field | Type and values |
|---|---|
| `format` | the text `stitchwren-project` |
| `schemaVersion` | whole number, 1 or more |
| `lastId` | the highest id that was ever given to an object, 0 to 2147483647 |
| `fewerThreadChanges` | true or false, false without the field. A writer leaves it out when it is false |
| `objects` | list in sewing order, at most 500 |
| `type` of an object | `importedDesign` |
| `id` | 1 to `lastId`, each once |
| `name` | the name of the imported file, 1 to 1000 characters. Only a label, never used as a path |
| `format` of an object | `pes` or `dst`, and the ending of `source` |
| `source` | `sources/`, 1 to 10 digits, a dot and the format |
| `xMicrons`, `yMicrons` | move right and down in thousandths of a millimeter, whole, at most 10,000,000 either way |
| `milliDegrees` | clockwise angle in thousandths of a degree, whole, 0 to 359999 |
| `mirrored` | true or false: left to right, before turning |
| `scale` | 0.1 to 10, written so that the very same double comes back |
| `threads` | object. A key is the number of a part of the source, see below, written without leading zeros |
| `color` | `#RRGGBB` with capital letters |
| `brand`, `code`, `name` of a thread | text, at most 10,000 characters |
| `fixes` | list in the order they were applied, at most 100 |

Lengths of text count UTF-16 code units. No JSON text is longer than 100,000 of them, no number longer than 100
characters, and nothing is nested deeper than 32. NaN and infinity are not numbers here. No field is there twice and
nothing follows the closing brace.

All sources together hold at most 10,000,000 stitches, counted once for each object that uses them. A source also has
to pass the limits of its codec, such as at most 2,000,000 commands and 1000 parts.

How a transform moves the stitches, with its rounding to steps of 0.1 mm, is in the sections "Transform" and "Steps of
0.1 mm" of [document-model.md](document-model.md).

## The numbers of the parts

Changed threads hang on the parts of a source, counted from 0 in the order of the file. A key has to be the number of
a part that is there.

* **PES:** the stitches of the PEC section. Each color change there (`FE B0`) starts the next part, also a part without
  a stitch. When there is exactly one part more than the header names threads, there is more than one part, and the last
  one is empty, it doesn't count.
* **DST:** each color change record starts the next part, also an empty one. None is dropped.

Changed threads go onto the source parts before any fix, so a fix that removes or joins parts doesn't move them.

## Fixes

A fix is an object with a `type`. It works on the whole design after all objects were placed, in the order of the
list. Lengths are measured between positions rounded to 0.1 mm.

| `type` | Other fields | What it does |
|---|---|---|
| `removeEmptyParts` | none | Removes the parts without a stitch. Their jumps and trims move to the start of the next part that sews, or to the end of the last one. A design that sews nothing stays |
| `fitInField` | `widthMm`, `heightMm` (1 to 10000), `shrinks` (true or false) | See below. `shrinks` only names the fix for a person |
| `mergeShortStitches` | none | See below |
| `splitLongStitches` | none | See below |
| `joinSameThread` | none | Joins neighboring parts whose threads agree in color, name, brand and code. A trim goes after the last stitch of the earlier part, unless it was cut there already, when the later one sews |

**fitInField** takes a sewing field of this size around the hoop center. It centers the area that is stitched. If jumps
then reach outside, it centers the area of stitches and jumps instead. If neither fits, it shrinks around the center of
the same two areas, in the same order, by no less than 0.9. If that isn't enough, nothing changes. When the design
then starts with a stitch more than 12.1 mm from the hoop center, a jump there goes in front of it.

**mergeShortStitches** works on lines: stitches of one part without a trim or a jump to another place. A stitch under
0.3 mm is short. Stitches that start within 1.5 mm of thread from the start of the line, or end within 1.5 mm of its
end, tie the thread off and are left alone. In each run of 3 or more short stitches, a needle point is left out while
it is under 0.3 mm from the last point that stays. The run still ends where it did.

**splitLongStitches** looks at each stitch that is over 12.1 mm from where the needle is (the needle starts at the hoop
center). When the needle is where the last stitch of this part left it, with no trim since, the stitch is sewn in the
fewest equal parts that are each at most 12.1 mm. Otherwise a jump to its end goes in front of it.

## Fewer thread changes

With `fewerThreadChanges`, the parts of all objects together may be sewn in another order than the list, so that the
thread is changed less often. It works on the parts after all fixes. Only parts that lie completely apart change places,
and neighbors with the same thread then become one part, so what is sewn over what stays as it was. Without it, the
order is the one of the objects and of their parts.

The exact rule, with the distance that counts as apart and the stops that no part moves across, is in the section "Fewer
thread changes" of [document-model.md](document-model.md). A reader has to follow it to sew the same. With the switch on,
`joinSameThread` leaves joining across a stop to that rule, as the same section says.

## What a reader refuses

Nothing from a project is ever written to disk under a name that the project gives. A reader refuses the file, with a
message and without changing it, when:

* the container isn't as described above;
* a name starts with `/`, has a `..` step, a backslash, a colon or a zero byte, or two names differ at most in capitals;
* there is an entry that the document has no use for, or a source that is missing (an empty `sources/` folder entry is
  passed over);
* a source isn't a design of its format;
* a limit above is passed, a value has another type or is out of range;
* there is a field, a type of object or a fix that it doesn't know.

The preview isn't needed to open a project. The library reads only the preview and the start of `document.json`. A
picture that is larger than 1024 pixels on a side or isn't a PNG is not unpacked, and the library shows the project as
broken. The next save draws a new one.

## How a file is saved

This is the same for a project and for a design for the machine (`SafeWrite`). Nothing guesses from the content whose
a file is or whether a design is whole.

1. What is under the name is read into memory. A file that can't be read, or is larger than 64 MB, is left alone.
   When it holds what the last save to this name wrote without reading it back, that save was fine after all. If it
   also holds what is saved now, nothing is written and it counts as saved.
2. The new file is written to `stitchwren-<8 hex digits>.tmp` beside it, flushed, read back and compared. If it differs,
   that temporary file is deleted and the old file was never touched.
3. Right before the rename the file under the name is read again. If it isn't the one that the person agreed to
   replace, nothing is renamed and the person is asked. A yes to that question counts for the file as it was when the
   question came, so a project or a design that changes while it is open is asked about again.
4. The temporary file is renamed.
5. The file is read back under its name, and tried again for about a second and a half if it can't be read. The same
   bytes mean saved.

Anything else after step 4, or a rename that failed and left neither the old nor the new bytes, counts as not saved, and
earlier saved states of that file don't count any more:

| What is there | What happens |
|---|---|
| A design that isn't what was written | It is moved to `<name>.unchecked`, whoever wrote it. The old design is not put back under the name, so nobody sews it for the new one. |
| A project that isn't what was written, and is a whole project | It stays, and ours is written beside it as `<name>-mine.stitchwren`. |
| A project that isn't whole | It is moved to `<name>.unchecked`. |
| Nothing | Nothing is moved. |
| A file that can't be read, or a drive that is gone | Nobody knows. The file stays where it is. |

The bytes from step 1 are then written from memory to `<name>.before`, unless they are what was found, or a `.before`
file already holds the same bytes. A name that is taken gets a number. No save removes a `.before` or `.unchecked`
file of an earlier one or writes over it, and no machine shows them as designs. A copy is written to
`stitchwren-copy-<hex>-<hex>.tmp` first and then moved to its name without replacing anything. A save removes only such
a draft that it couldn't write whole; nothing else removes one. A copy that can't be read back yet is said to be written
and not checked. The message names each file that is left.

When the file can't be read in step 5, and what it replaced was what the last save wrote, no copy is made of it. So a
file that a virus scanner or a cloud program holds for long gets one `.before`, not one per save.

What isn't guaranteed:

* No copy of the old file is made before the rename. If `.before` can't be written afterwards, because the drive is full
  or gone, or if the app or the computer stops between steps 4 and 5 on a drive that breaks files while renaming, the
  old bytes are lost. The message says so where the app still runs.
* A file that is held and also broken: the bytes of the save before are then lost, since no copy was made of them.
  The message says that none was made.
* What the app remembers about a save that wasn't read back is gone when it closes. The next save then makes a copy.
* Between the look in step 3 and the rename, another program or a second start of Stitchwren can still change the file,
  and that change is then replaced without a word. The gap is one rename. Nothing locks the file.
* A second start that saves the same design between steps 4 and 5 is told that it was saved, and its file is then moved
  to `.unchecked` by the first one.
* FAT32 and exFAT, and some network folders, can't replace a file in one step. A drive that is pulled out during the
  rename can be left without a file under the name.
* On a Mac and on Linux, moving a file without replacing is a look and a move. A program that makes a file under the
  name of a copy or of `.unchecked` in between loses it. On Windows the system does both in one step.
* Flushing asks the system to put the bytes on the drive. A drive or a server may still hold them in memory, and reading
  back may be answered from memory. Windows can't flush a folder.
* On a Mac the hidden `._` files of the written files are removed.

A successful save also removes `stitchwren-<8 hex digits>.tmp` files in that folder that are older than seven days.
Such a file is only ever an unfinished new one, which a killed save left behind.

## Versions

A reader opens only the versions it knows. It reads `schemaVersion` before anything else, with only those limits that
protect memory and time, because a later version may have other limits and names. With a higher version it says that a
newer Stitchwren made the file, and it never changes or replaces that file. A file is only replaced without a question
when it is proven to be a project of a known version. When the version can't be told, the person is asked whether to
replace a file that can't be read.

**A writer always writes the lowest `schemaVersion` that can hold the document**, so that projects without new features
still open in older apps. After version 1 is released:

* anything new that is written gets the next version, and only documents that use it are written with that version;
* a newer reader takes a default for a field that an older version didn't have;
* a later version keeps `document.json` with `format` and `schemaVersion` in a ZIP, so that older apps can tell that it
  is newer.

A field that a reader doesn't know is refused rather than skipped, because saving would drop it without a word.

`files/src/test/resources/projects/version-1.stitchwren` is a project of version 1, and `version-1.pes` beside it is
what is sewn from it. `version-1.reordered.stitchwren` and `version-1.reordered.pes` are a second such pair, with
`fewerThreadChanges` on. None of them is written again. Every later version has to open the project and write the same PES.
