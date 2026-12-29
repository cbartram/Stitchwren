# Stitchwren

Machine embroidery app, Java 25 and JavaFX 25. See README.md for commands and modules.

## Rules
- A wrong file can ruin a garment or break a needle. Correct PES output beats everything else.
- `core`, `formats`, `engine` and `render` never touch JavaFX, the clock, the network or global state.
  `ModuleRulesTest` in `app` enforces it.
- Only `wifi` uses the network, only to private and link local addresses. Tests talk to its `FakeMachine` on this
  computer, never to a device. See `docs/machine-wifi.md`.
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
- Everything that shows a design draws it with `PlanRenderer`. When a golden image test fails, look at the pictures in
  `render/build/reports/tests/golden`. Only write new ones with `-PupdateGoldenImages` when the change is intended.
- JUnit stays on 5.x until jqwik supports 6.
- `app --measure` moves a 100,000 stitch design on the hoop canvas, then drags a design, drags the handle of the
  timeline and plays, and prints the frame times. It opens a window.

## Changelog and releases
- What a person notices goes into `CHANGELOG.md` under "Unreleased" with the change itself, in plain words, one line for
  each entry, below "What's new", "What's changed" or "What's fixed". Say there too what nobody has tried yet.
- A release gives that part its version and date. The workflow makes the release page from it, and the title is
  "Stitchwren v0.x.0". Don't write notes by hand on GitHub. Only the owner decides about a release.

## Project board
Open work is on https://github.com/users/cbartram/projects/4. Issue #1 is the epic for phase 1, with the order of its
stories and the rules they share.

- Move a card to In progress when you start, and to In review when it is done and tested. Only the owner moves cards to
  Done.
- A new issue goes on the board when it is filed, with Priority and Size. Ready means that nothing blocks it.
- When a story is finished, move the stories that it blocked from Backlog to Ready.

```bash
gh project item-list 4 --owner cbartram --limit 100 --format json \
  --jq '.items[] | "\(.id) #\(.content.number) \(.status) \(.priority) \(.size) \(.title)"'
gh project item-add 4 --owner cbartram --url <issue url>
gh project item-edit --project-id PVT_kwHOAB5NJc4BxNvA --id <item id> --field-id <field> --single-select-option-id <option>
```

| Field | Id | Options |
|---|---|---|
| Status | `PVTSSF_lAHOAB5NJc4BxNvAzhvGxJ4` | Backlog `f75ad846`, Ready `61e4505c`, In progress `47fc9ee4`, In review `df73e18b`, Done `98236657` |
| Priority | `PVTSSF_lAHOAB5NJc4BxNvAzhvGxKo` | P0 `79628723`, P1 `0a877460`, P2 `da944a9c` |
| Size | `PVTSSF_lAHOAB5NJc4BxNvAzhvGxKs` | XS `6c6483d2`, S `f784b110`, M `7515a9f1`, L `817d0097`, XL `db339eb2` |
