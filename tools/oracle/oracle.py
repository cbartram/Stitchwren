# SPDX-License-Identifier: GPL-3.0-only
"""Compares the Java codecs with pyembroidery. Run it with ./gradlew :formats:oracle"""
import io
import math
import random
import shutil
import subprocess
import sys
from pathlib import Path

import pyembroidery as pe
from pyembroidery.DstReader import dst_read_header, dst_read_stitches
from pyembroidery.PecReader import read_pec

PES_VERSIONS = {"v1": "1", "v1t": "1t", "v6": "6", "v6t": "6t"}
THUMBNAIL = 228


# ---- designs: a list of (palette number, commands), where a command is ("S"|"J", x, y) in mm or ("T",)

def spiral(turns, step, cx=0.0, cy=0.0):
    points = [(cx + a / 40 * math.cos(a), cy + a / 40 * math.sin(a)) for a in (i * step for i in range(turns))]
    return [("S", x, y) for x, y in points]


def random_design(rng, blocks, length, reach):
    design = []
    for _ in range(blocks):
        commands, x, y = [], rng.uniform(-reach, reach), rng.uniform(-reach, reach)
        for _ in range(rng.randint(1, length)):
            kind = rng.random()
            if kind < 0.75:
                x = max(-reach, min(reach, x + rng.gauss(0, 3)))
                y = max(-reach, min(reach, y + rng.gauss(0, 3)))
                commands.append(("S", x, y))
            elif kind < 0.9:
                x, y = rng.uniform(-reach, reach), rng.uniform(-reach, reach)
                commands.append(("J", x, y))
            else:
                commands.append(("T",))
        commands.append(("S", x, y))
        design.append((rng.randint(1, 64), commands))
    return design


def designs():
    rng = random.Random(700)
    result = {
        "one_stitch": [(20, [("S", 0.0, 0.0)])],
        "spiral": [(5, spiral(600, 0.11))],
        "two_spirals": [(5, spiral(200, 0.2, -20)), (2, [("T",), ("J", 20.0, 0.0)] + spiral(200, 0.2, 20))],
        "same_color_twice": [(9, spiral(30, 0.3)), (9, spiral(30, 0.3, 5)), (10, spiral(30, 0.3, 9))],
        "color_returns": [(9, spiral(30, 0.3)), (10, spiral(30, 0.3, 5)), (9, spiral(30, 0.3, 9))],
        "all_64_threads": [(n, [("J", n / 2, 0.0), ("S", n / 2, 0.0), ("S", n / 2, 9.0)]) for n in range(1, 65)],
        "255_blocks": [(1 + n % 7, [("S", n / 5, 0.0), ("S", n / 5, 3.0)]) for n in range(255)],
        "form_limits": [(1, [("S", sum(range(-68, u)) / 10 % 90, -u / 10) for u in range(-68, 69)])],
        "long_moves": [(1, [("S", -100.0, -100.0), ("S", 100.0, 100.0), ("J", -100.0, 100.0), ("S", -100.0, 100.0)])],
        "odd_trims": [(3, [("T",), ("T",), ("S", 1.0, 1.0), ("T",), ("J", 1.0, 1.0), ("S", 2.0, 1.0), ("T",)]),
                      (4, [("J", 5.0, 5.0), ("J", 9.0, 5.0), ("S", 9.0, 5.0), ("T",), ("S", 9.0, 9.0)])],
    }
    for i in range(20):
        result["random_%02d" % i] = random_design(rng, rng.randint(1, 9), 5 * 2 ** (i % 7), rng.choice([10, 49.9, 90]))
    return result


def clean_designs():
    """Designs that pyembroidery writes without changes: whole units, a trim before every jump except the first, and a
    stitch wherever a jump lands."""
    rng = random.Random(1)
    result = {}
    for i in range(20):
        design = []
        for block, thread in enumerate(rng.sample(range(1, 65), rng.randint(1, 8))):
            commands = []
            for part in range(rng.randint(1, 5)):
                x, y = rng.randint(-450, 450), rng.randint(-450, 450)
                commands += [] if block == part == 0 else [("T",)]
                commands += [("J", x / 10, y / 10), ("S", x / 10, y / 10)]
                for _ in range(rng.randint(1, 60)):
                    x, y = x + rng.randint(-90, 90), y + rng.randint(-90, 90)
                    commands.append(("S", x / 10, y / 10))
            design.append((thread, commands))
        result["clean_%02d" % i] = design
    return result


# ---- the common form for comparing: ("S"|"J", x, y) in 0.1 mm, ("T",), ("B", palette number)

def units(mm):
    return math.floor(mm * 10 + 0.5)


def expected_events(design):
    events = []
    for thread, commands in design:
        events.append(("B", thread))
        events += [c if c[0] == "T" else (c[0], units(c[1]), units(c[2])) for c in commands]
    return normalize(events)


def normalize(events):
    """Drops a jump that goes nowhere right after a trim. A file can't tell it from the trim alone."""
    result, position = [], (0, 0)
    for event in events:
        if event[0] in "SJ":
            if event[0] == "J" and event[1:] == position and result and result[-1] == ("T",):
                continue
            position = event[1:]
        result.append(event)
    return result


def merge_jumps(events):
    """For DST, which splits jumps and has no other way to say trim. Threads are lost as well."""
    result, position, start = [], (0, 0), (0, 0)
    for event in events:
        if event[0] == "B":
            event = ("B",)
        if event[0] == "J":
            position = event[1:]
            if result and result[-1][0] == "J":
                result.pop()
            if position != start:
                result.append(event)
            continue
        if event[0] == "S":
            position = event[1:]
        start = position
        result.append(event)
    return result


def pattern_events(pattern):
    names = {pe.STITCH: "S", pe.JUMP: "J", pe.TRIM: "T", pe.COLOR_CHANGE: "B", pe.STOP: "B"}
    threads = [int(t.catalog_number) if t is not None else 0 for t in pattern.threadlist] or [0]
    events, block = [("B", threads[0])], 0
    for x, y, command in pattern.stitches:
        command &= pe.COMMAND_MASK
        if command == pe.END:
            break
        name = names[command]
        if name == "B":
            block += 1
            events.append(("B", threads[block] if block < len(threads) else 0))
        else:
            events.append((name,) if name == "T" else (name, int(x), int(y)))
    return normalize(events)


def read_with_pyembroidery(path):
    data = path.read_bytes()
    stream, pattern = io.BytesIO(data), pe.EmbPattern()
    if path.suffix == ".dst":
        dst_read_header(stream, pattern)
        dst_read_stitches(stream, pattern)
        pattern.threadlist = []
    else:
        stream.seek(int.from_bytes(data[8:12], "little"))
        read_pec(stream, pattern)
    return pattern_events(pattern)


def read_plan(path):
    events = []
    for line in path.read_text(encoding="utf8").splitlines():
        parts = line.split(" ")
        if parts[0] == "W":
            continue
        if parts[0] == "B":
            events.append(("B", int(parts[1])))
        else:
            events.append((parts[0],) + tuple(round(float(v) * 10) for v in parts[1:]))
    return normalize(events)


# ---- writing with pyembroidery

def to_pattern(design, name):
    pattern, palette = pe.EmbPattern(), pe.EmbThreadPec.get_thread_set()
    pattern.metadata("name", name)
    x = y = 0
    for i, (thread, commands) in enumerate(design):
        if i:
            pattern.add_stitch_absolute(pe.COLOR_CHANGE, x, y)
        pattern.add_thread(palette[thread])
        for command in commands:
            if command[0] != "T":
                x, y = units(command[1]), units(command[2])
            pattern.add_stitch_absolute({"S": pe.STITCH, "J": pe.JUMP, "T": pe.TRIM}[command[0]], x, y)
    pattern.add_stitch_absolute(pe.END, x, y)
    return pattern


def needle_positions(events):
    result = []
    for event in events:
        if event[0] == "S" and (not result or result[-1] != event[1:]):
            result.append(event[1:])
    return result


def unexplained(actual, expected):
    """What pyembroidery's writer can't have done. It adds a stitch at the start and wherever a jump lands."""
    landings = {(0, 0)} | {e[1:] for e in expected if e[0] == "J"}
    remaining, problems = needle_positions(expected), []
    for position in actual:
        if remaining and remaining[0] == position:
            remaining.pop(0)
        elif position not in landings:
            problems.append(("invented", position))
    return problems + [("lost", position) for position in remaining]


def stitch_section(data):
    pec = int.from_bytes(data[8:12], "little")
    return pec + 512 + int.from_bytes(data[pec + 514:pec + 517], "little")


class Checks:
    def __init__(self):
        self.counts, self.failures = {}, []

    def same(self, kind, name, actual, expected):
        self.counts[kind] = self.counts.get(kind, 0) + 1
        if actual == expected:
            return
        at = next((i for i, (a, b) in enumerate(zip(actual, expected)) if a != b), min(len(actual), len(expected)))
        self.failures.append("%s, %s: differs at %d of %d and %d: got %s, expected %s" % (
            kind, name, at, len(actual), len(expected), actual[at:at + 4], expected[at:at + 4]))


def main(java, classpath, work):
    root = Path(work)
    shutil.rmtree(root, ignore_errors=True)
    (root / "plans").mkdir(parents=True)
    (root / "py").mkdir()
    clean = clean_designs()
    everything = {**designs(), **clean}
    for name, design in everything.items():
        lines = []
        for thread, commands in design:
            lines.append("B %d" % thread)
            lines += [" ".join([c[0]] + [repr(float(v)) for v in c[1:]]) for c in commands]
        (root / "plans" / (name + ".plan")).write_text("\n".join(lines), encoding="utf8", newline="\n")
        for suffix, version in PES_VERSIONS.items():
            pe.write_pes(to_pattern(design, name), str(root / "py" / f"{name}.{suffix}.pes"),
                         {"version": version, "encode": False})
        pe.write_pes(to_pattern(design, name), str(root / "py" / f"{name}.encoded.pes"))
        pe.write_dst(to_pattern(design, name), str(root / "py" / f"{name}.dst"))

    subprocess.run([java, "-cp", classpath, "io.github.cbartram.stitchwren.formats.oracle.OracleBridge", work],
                   check=True)

    checks = Checks()
    for name, design in everything.items():
        expected = expected_events(design)
        for form in ("smallest", "full"):
            path = root / "java" / f"{name}.{form}.pes"
            checks.same("we write PES, pyembroidery reads", path.name, read_with_pyembroidery(path), expected)
            public = pe.read(str(path))
            checks.same("the public pyembroidery reader agrees", path.name,
                        needle_positions(pattern_events(public)), needle_positions(expected))
        path = root / "java" / f"{name}.dst"
        ours, theirs = merge_jumps(read_with_pyembroidery(path)), merge_jumps(expected)
        if name in clean:
            checks.same("we write DST, pyembroidery reads", path.name,
                        [e for e in ours if e != ("T",)], [e for e in split_long(theirs) if e != ("T",)])
        checks.same("we write DST, the needle ends every move in place", path.name,
                    [e for e in needle_positions(theirs) if e not in set(needle_positions(ours))], [])
    for path in sorted((root / "py").iterdir()):
        design = everything[path.name.split(".")[0]]
        ours, theirs = read_plan(root / "py-read" / (path.name + ".plan")), read_with_pyembroidery(path)
        if path.suffix == ".dst":
            checks.same("pyembroidery writes DST, we read", path.name, merge_jumps(ours), merge_jumps(theirs))
        else:
            checks.same("pyembroidery writes PES, we read", path.name, ours, theirs)
            if ".encoded." not in path.name:
                checks.same("no stitch of the original design is lost, moved or invented", path.name,
                            unexplained(needle_positions(ours), expected_events(design)), [])
    for name in clean:
        for form, version in (("smallest", "v1t"), ("full", "v1")):
            ours = (root / "java" / f"{name}.{form}.pes").read_bytes()
            theirs = (root / "py" / f"{name}.{version}.pes").read_bytes()
            checks.same("identical PES bytes up to the thumbnails", f"{name}.{form}",
                        ours[:stitch_section(ours)], theirs[:stitch_section(theirs)])
            checks.same("identical PES file size", f"{name}.{form}", [len(ours)], [len(theirs)])

    for kind, count in checks.counts.items():
        failed = sum(f.startswith(kind) for f in checks.failures)
        print("%4d checked, %d failed: %s" % (count, failed, kind))
    print("%d designs" % len(everything))
    for failure in checks.failures[:12]:
        print("FAILED", failure)
    sys.exit(1 if checks.failures else 0)


def split_long(events):
    """Splits stitches the way a DST file has to."""
    result, position = [], (0, 0)
    for event in events:
        if event[0] == "S":
            dx, dy = event[1] - position[0], event[2] - position[1]
            parts = max(1, math.ceil(max(abs(dx), abs(dy)) / 121))
            result += [("S", position[0] + int(dx * p / parts), position[1] + int(dy * p / parts))
                       for p in range(1, parts)]
        if event[0] in "SJ":
            position = event[1:]
        result.append(event)
    return result


if __name__ == "__main__":
    main(*sys.argv[1:])
