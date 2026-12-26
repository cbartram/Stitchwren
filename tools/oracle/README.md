# Oracle

Compares our PES and DST code with [pyembroidery](https://github.com/EmbroidePy/pyembroidery) (MIT). This is a
development tool. The normal build never runs it and doesn't need Python.

```bash
python -m venv tools/oracle/.venv
tools/oracle/.venv/Scripts/python -m pip install -r tools/oracle/requirements.txt   # bin/python on a Mac
./gradlew :formats:oracle
```

What it checks, on designs that it generates from a fixed seed:

1. **We write, pyembroidery reads.** Same stitches, jumps, trims, color changes and thread colors.
2. **pyembroidery writes, we read.** Same result as pyembroidery reading its own file, for PES versions 1 and 6 in both
   forms, and for DST. The needle positions must also match the design that went in.
3. **Same bytes.** For designs without anything pyembroidery treats in its own way, both write identical files up to
   the thumbnails, in both PES forms, and identical DST stitches.

`sewtest.py <folder>` reads the sew test files with pyembroidery and prints what it finds.
