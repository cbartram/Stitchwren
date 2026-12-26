# Stitchwren

Machine embroidery app, Java 25 and JavaFX 25. See README.md for commands and modules.

## Rules
- A wrong file can ruin a garment or break a needle. Correct PES output beats everything else.
- `core`, `formats`, `engine` and `render` never touch JavaFX, the clock, the network or global state.
  `ModuleRulesTest` in `app` enforces it.
- Positions are millimeters as `double`, X right, Y down, origin at the hoop center. 0.1 mm integers only inside
  `formats`.
- Machine limits come from `engine/src/main/resources/machines`, never from constants in code.
- Never write a file that failed validation.
- Files are untrusted input. A reader ends in a result or a `DesignFormatException`, never in another exception.
- Source files start with `// SPDX-License-Identifier: GPL-3.0-only`. Ported code is listed in NOTICE.md.
- Test files are generated, never purchased or downloaded designs.

## Working here
- Run `./gradlew :formats:oracle` after any change to a codec. It needs the setup in tools/oracle/README.md.
- `docs/file-formats.md` records where we differ from pyembroidery on purpose. Keep it true.
- JUnit stays on 5.x until jqwik supports 6.
- `app/.../drawlab` is an experiment and will be replaced.
