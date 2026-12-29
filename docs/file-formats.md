# File format notes

What the code in `formats` writes and accepts, and where it differs from pyembroidery on purpose. Little of it has been
confirmed on a machine: an SE700 accepted a square of the full 100 x 100 mm, and sewed a design that lies 30 mm right of
the center there. Whether it cuts the thread at a trim isn't known. See the answers in the
[sewing checklist](sewing-checklist.md).

## PES

All integers are little endian unless noted, and lengths are in units of 0.1 mm.

| Offset | Size | Value |
|---|---|---|
| 0 | 8 | `#PES0001` |
| 8 | 4 | Absolute offset of the PEC section |
| 12 | varies | Smallest form: 10 zero bytes, so the PEC section starts at 22. Full form: the design objects |

The **PEC section** holds everything the machine sews. Offsets are from its start:

| Offset | Size | Value |
|---|---|---|
| 0 | 20 | `LA:`, the name padded to 16 characters, `0D` |
| 20 | 12 | Spaces |
| 32 | 4 | `FF 00 06 26`: thumbnails are 6 bytes wide and 38 rows high |
| 36 | 12 | Spaces |
| 48 | 1 | Number of blocks minus 1. `FF` means none |
| 49 | n | One palette number per block, 1 to 64 |
| 49 + n | to 511 | Spaces |
| 512 | 2 | Zero |
| 514 | 3 | Length L, from offset 512 to the end of the stitches, with the end marker |
| 517 | 3 | `31 FF F0` |
| 520 | 4 | Width and height |
| 524 | 4 | `E0 01 B0 01` |
| 528 | varies | Stitches |
| 512 + L | 228 x (n + 1) | Thumbnails: the whole design, then one per block, lowest bit on the left |

**Stitches** are pairs of dx and dy from the previous needle position:

- One byte, `value & 7F`, for a stitch when the value is from -63 to 62. The form can hold -64 to 63 and the reader
  accepts that, but pyembroidery never writes the extremes, so neither do we.
- Two bytes, big endian, `8000 | flags << 8 | value & 0FFF`. Jump is `10` and trim is `20`, set on both axes.
- A trim entry means "cut, then move". A trim and the jump after it share one entry.
- `FE B0` and then `02`, `01`, `02` in turn is a color change. `FF` is the end.

**The end marker needs a zero after it.** pyembroidery stops only at `FF 00`. The zero is the first byte of the first
thumbnail, so the top row of a thumbnail has to stay empty.

**Differences from pyembroidery**

| Topic | pyembroidery | Stitchwren | Why |
|---|---|---|---|
| Jumps | Writes the first as a jump and all later ones as trims | Writes what the plan says | The plan decides where to cut. Tests 6, 10 and 11 show whether the machine cares |
| Landing after a jump | Adds a stitch in place when the next move is diagonal | Adds nothing | A codec shouldn't invent stitches |
| Start without a jump | Can add a stitch at the center of the hoop | Adds nothing | Same |
| Name | First 8 characters | First 16, without accents | The field holds 16 |
| Thread matching | Order depends on a Python set | By brand and number, then by the very color, then closest pairs first | A thread that is in the palette always keeps its own entry, and the result never changes. See below |
| Thumbnails | Dots inside a drawn frame | Lines without a frame | Easier to recognize |

Two threads of a design never get the same palette number. When two want the same one, a thread that is that preset by
brand and number gets it first, then a thread with exactly its color value, and then the closest pairs are matched.
Ties go by the color value, brand, number and name of the thread, and last by the palette number. The order of sewing
has no say, so sewing the parts in another order shows the same threads on the machine.

For designs without any of these cases both write identical bytes up to the thumbnails, in both forms. The oracle checks
this, see `tools/oracle`.

**Limits:** 255 blocks, 64 different threads, 204.7 mm per entry (longer moves are split), and 1.6 m from the center.

## DST

A 512 byte text header, then records of three bytes. Y points up in the file. A record moves at most 12.1 mm per axis.

- Longer stitches and jumps are split into equal parts.
- There is no trim command. We write three small jumps that return to the same place, as pyembroidery does. Three or
  more jumps in a row are read as a trim, so a plain jump of more than 24.2 mm comes back with a trim.
- pyembroidery swings those jumps 0.2 mm to both sides of the needle. Where one side lies beyond everything that the
  design goes to, we swing to the other side only, so that a trim at the edge of the sewing field stays inside of it.
- A machine cuts the thread there too. When a design would be cut in a DST file where it has no trim, between two
  stitches of one thread, the check before saving warns and says how many extra cuts there are (`DST_CUTS`).
- There are no thread colors. The reader uses placeholders and says so.
- `+Y` in our header is the extent upwards, to match `AY` and the stitch records. pyembroidery puts the downward extent
  there.

**Files without an end record.** The end record is how a reader knows that nothing is missing. pyembroidery reads a file
without one and says nothing. We read it only when the bytes after the header are whole records and their number is the
`ST` value in the header, or one less. The design then carries the warning that it may be incomplete. Any other file
without an end record is refused as cut off.

A matching count doesn't prove that the file is whole, which is why the warning stays. Programs count `ST`
differently:

- We count every record, the end record among them.
- pyembroidery counts the commands of its design, the end among them, and a trim once although it writes three records.
  So its `ST` is smaller than the number of records by two for each trim.

So a complete file from pyembroidery that has trims and lost its end record is refused. A file of theirs that was cut
off can happen to match its own count, and is then read with the warning.

A DST file that we wrote can only be read after a cut when just the end record is gone, and then no stitch is missing.
