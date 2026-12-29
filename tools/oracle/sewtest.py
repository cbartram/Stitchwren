# SPDX-License-Identifier: GPL-3.0-only
"""Reads the sew test files with pyembroidery and checks them against what each test needs.

    python tools/oracle/sewtest.py sewtest
"""
import sys
from pathlib import Path

import pyembroidery as pe

# Name: (width, height, center x, trims, color changes, stitches or None when the number doesn't matter)
EXPECTED = {
    "T1_FLIP.pes": (260, 400, 0, 1, 1, None),
    "T2_FULL.pes": (260, 400, 0, 1, 1, None),
    "T3_EDGE.pes": (1000, 1000, 0, 0, 0, None),
    "T4_EDGE99.pes": (990, 990, 0, 0, 0, None),
    "T5_OFFSET.pes": (150, 150, 300, 0, 0, None),
    "T6_TRIM.pes": (350, 250, 0, 3, 0, None),
    "T7_COLORS.pes": (810, 100, 0, 0, 11, None),
    "T8_LARGE.pes": (960, 960, 0, 0, 0, 99000),
    "T9_DST.dst": (260, 400, 0, 1, 1, None),
    "T10_SAME.pes": (640, 150, 20, 4, 0, None),
    "T11_TWO.pes": (640, 0, 20, 1, 3, None),
}


def main(directory):
    failed = False
    for name, expected in EXPECTED.items():
        pattern = pe.read(str(Path(directory) / name))
        needles = [(s[0], s[1]) for s in pattern.stitches if s[2] & pe.COMMAND_MASK == pe.STITCH]
        left, right = min(x for x, _ in needles), max(x for x, _ in needles)
        top, bottom = min(y for _, y in needles), max(y for _, y in needles)
        count = {c: sum(s[2] & pe.COMMAND_MASK == c for s in pattern.stitches) for c in (pe.TRIM, pe.COLOR_CHANGE)}
        actual = (right - left, bottom - top, (left + right) / 2, count[pe.TRIM], count[pe.COLOR_CHANGE],
                  len(needles) if expected[5] else None)
        good = actual == expected
        failed |= not good
        threads = ", ".join(t.description for t in pattern.threadlist) or "no colors"
        print("%-6s %-14s %5.1f x %5.1f mm, %6d stitches, %d trims, %s" % (
            "OK" if good else "WRONG", name, actual[0] / 10, actual[1] / 10, len(needles), actual[3], threads))
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main(sys.argv[1])
