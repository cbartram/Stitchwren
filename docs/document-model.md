# Documents, objects and the plan

The app holds a `Document`, and works the plan out from it. Nothing edits a plan by hand: a change makes a new
document, and the chain makes its plan.

## Types

| Type | Where | What it holds |
|---|---|---|
| `ObjectId` | `core` | which object a block came from. `NONE` for blocks of a file, or of more than one object |
| `Transform` | `core` | position, angle, mirrored and scale of an object |
| `StitchBlock` | `core` | thread, `ObjectId` and commands |
| `Document` | `engine.document` | the objects in sewing order, the applied corrections, and the last id that was given out |
| `DesignObject` | `engine.document` | sealed. Today only `ImportedDesign` |
| `ImportedDesign` | `engine.document` | id, the file it came from, the stitches as read, its transform, and the changed threads by block |
| `SourceFile`, `FileBytes` | `engine.document` | name, format, bytes and reader warnings of a file, as they were read |
| `Correction` | `engine.validate` | the change behind a fix, as data. `Fix.label` names it for a person |
| `Stitched` | `engine.document` | a plan, and for each block the `BlockRef`s (object and source block) it is made of |
| `PlanStep`, `PlanChain` | `engine.document` | the steps, and their one order |

A document never changes. Ids come from the document, so the same document always gives the same plan. Two documents
are equal when they hold the same objects and corrections, whatever `lastId` says. An older state is taken back with
`current.backTo(older)`, which keeps the highest `lastId`, so an id is never given out to a second object and a
selection can't jump to a newer one.

**Two blocks are equal when they sew the same**: thread and commands. The `ObjectId` doesn't count, because no file
can hold it. So a plan that was read back equals the plan that was written, and "is this already saved, or already on
the machine" asks about stitches and threads.

## The chain

`PlanChain` runs these steps in this order:

1. **generate**: the blocks of every object, with its changed threads, its transform and its id. An object that
   follows another one, or that has a transform, and starts with a stitch gets a jump to that place first.
2. **correct**: the corrections of the document, in the order they were applied.
3. **optimize**: nothing yet (fewer thread changes).
4. **finish**: nothing yet (lock stitches and trims).

Corrections are about the stitches of the objects, so they come before the order changes, and the finishing step has
the last word: a trim or a join from a correction gets its lock stitches too.

The result is what the canvas, the facts, the check and saving read. Validation is `DesignFiles.prepare` and
`DesignFiles.check` on that plan, so it sees what gets written.

The layers of a design live here:

| Layer | Place in the document |
|---|---|
| design as read | `ImportedDesign.source`, never changed |
| changed threads | `ImportedDesign.threads` |
| fixes | `Document.fixes`, above the threads |

Resetting the threads empties `threads` of every object and leaves the fixes. Taking back a fix removes the last one.

## Transform

A point `p` of the source goes to `move + turn(mirror(scale(p - c))) + c`, where `c` is the middle of the area that the
source sews. So turning, mirroring and scaling keep the object in its place, and the move is the only part that changes
where it is. Angles are clockwise on screen, and mirroring is left to right before turning.

The values are absolute and never pile up on the points. The move is kept in whole micrometers and the angle in whole
thousandths of a degree, so turning four times by a right angle, mirroring twice and moving back give the identity
again, exactly. The identity returns the very points of the source.

### Steps of 0.1 mm

Machine files hold positions in steps of 0.1 mm. The generate step puts `c` on the nearest step, and rounds the move to
whole steps. So right angles, mirroring and moves keep the shape of the stitches of the objects exactly, in the bytes of
the file. A correction runs after that, and "Split the long stitches" can put a split point 0.1 mm elsewhere after a
pure move.
`ShapeBytesProperties` checks that on files that were written and read back. The document keeps the move as it was
made, so many small moves add up right. A move is therefore shown up to 0.05 mm away from its value, and a design of
odd width turns around a point 0.05 mm beside its middle.

For other angles and for other scales, rounding each point is unavoidable. A stitch can then differ by 0.1 mm from the
exact shape.

### Limits

A document holds a scale from 0.1 to 10 and a move of up to 10 m, and `Transform` refuses the rest with an
`IllegalArgumentException`. These only keep nonsense out. **Arranging** has to add the limits for a person, as values in
`StartingValues`: the smallest and the largest scale, with a warning about the density, and how far an object may be
dragged or typed. It has to keep handles and number fields inside them, so that the exception is never reached.

## In the app

`DesignViewModel` holds the document and publishes the plan. A plan that needs no work on its points, or has at most
`QUICK_STITCHES` stitches, is worked out at once. A larger one is worked out in the background:
`workingProperty` is true, the old plan stays on screen, and nothing can be saved, sent or fixed until the new one is
there. An older result never replaces a newer one. A change whose plan can't be worked out is taken back, and the
changes before it stay.

## Undo and redo

* Every change goes through `DesignViewModel.change` with a name, which the Edit menu shows. A document that equals the
  one that is there is no step. Opening a design empties the history.
* `History` keeps documents, never plans. A step that is undone or redone goes through the same path as a change, with
  `backTo`, so its plan is worked out again.
* Each change that waits for its plan holds the history that belongs to it. When a plan fails, document and history go
  back together, so a failed change, undo or redo leaves everything as it was.
* A drag is one step through `beginGesture(name)`, which gives a `Gesture` with `change`, `end` and `cancel`. Any other
  change, undo, redo or another design ends it, and from then on it does nothing. When the change it
  began with is taken back, it starts from what is left.
* `History.bytes` estimates what only the history holds: thread maps, fixes, and the sources and file bytes of objects
  that the shown document no longer has. Above 64 MB the oldest steps go, and the newest always stays.
* The selected block follows its `Stitched.origins` to the new plan. When no block has the same ones, nothing is
  selected.
* `markSaved(document)` takes note of a save of the whole document. `saved` takes note of a design file, which holds a
  plan.

## For what comes next

### Arranging (#22)

* Objects are added with `Document.add` and changed with `Document.with`.
* A `FitInField` correction puts everything back into the middle, so it hides a move and also the finding "outside of
  the field". After a turn or another scale its name can be wrong too: "Center it" then shrinks, or does nothing at
  all. It has to be removed on every change of a transform, not only on a move.
* `unsavedChanges` lists threads and fixes, and knows nothing of moves. A move alone gives the line "The changes that
  you made".
* The facts, the suggested name, the question about a save that replaced the opened file and the note about DST all
  expect one file.
* A calculation that was overtaken is skipped if it hasn't started, but one that runs isn't cancelled. That matters
  while somebody drags.
* The limits for a person, see "Limits" above.
* `isQuick` counts a document with a transform and many stitches as slow, so a drag of a large design goes through the
  background.

### Fewer thread changes (#23) and lock stitches and trims (#24)

* Both are a `PlanStep`. They change `Stitched`, blocks and origins together.
* `isQuick` takes a document that wasn't moved and has no fixes for instant, whatever the new steps cost.
* The generate step adds jumps to the start of an object only in the order of the document. Parts that change places
  need jumps of their own.
* The sewing field has to get into the chain, which so far only has the document.
* A join before the optimize step (the `JoinSameThread` correction) makes one block of several, which can then only
  move as one, and has `ObjectId.NONE` when the objects differ.
* Which object a joined block came from is in `Stitched.origins`, which `DesignViewModel` doesn't publish.

### Project files (#25)

* `Document` is what gets written. A `Correction` is plain data, and `ImportedDesign.file` has the bytes exactly as
  they were read, so a later save over that file loses nothing.
* `DesignViewModel.open` opens a project too. The format is in [project-format.md](project-format.md). A new field of
  `Document` or of an object has to be written and read in `ProjectJson`.

## How long it takes

`PlanChain.run` for one design of 100,000 stitches, on the runtime of the packaged app on a Windows PC with 32
threads, warm, while other builds ran. Median of five runs, each the median of 101 calls.

| Document | Time |
|---|---|
| not moved | under 0.01 ms |
| turned by 17 degrees | 6.1 ms |
| turned by 17 degrees, with three fixes | 22.9 ms |

The times don't include the check and the drawing that follow. A design of 20,000 stitches turned by 17 degrees took
under 1 ms, which is why plans of that size are worked out at once.
