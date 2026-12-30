# Documents, objects and the plan

The app holds a `Document`, and works the plan out from it. Nothing edits a plan by hand: a change makes a new
document, and the chain makes its plan.

## Types

| Type | Where | What it holds |
|---|---|---|
| `ObjectId` | `core` | which object a block came from. `NONE` for blocks of a file, or of more than one object |
| `Transform` | `core` | position, angle, mirrored and scale of an object |
| `StitchBlock` | `core` | thread, `ObjectId` and commands |
| `Document` | `engine.document` | the objects in sewing order, the applied corrections, `fewerThreadChanges`, and the last id that was given out |
| `DesignObject` | `engine.document` | sealed. Today only `ImportedDesign` |
| `ImportedDesign` | `engine.document` | id, the file it came from, the stitches as read, its transform, and the changed threads by block |
| `SourceFile`, `FileBytes` | `engine.document` | name, format, bytes and reader warnings of a file, as they were read |
| `Correction` | `engine.validate` | the change behind a fix, as data. `Fix.label` names it for a person |
| `Stitched` | `engine.document` | a plan, and for each block the `BlockRef`s (object and source block) it is made of |
| `PlanStep`, `PlanChain` | `engine.document` | the steps, and their one order |

A document never changes. Ids come from the document, so the same document always gives the same plan. Two documents
are equal when they hold the same objects and corrections and agree on `fewerThreadChanges`, whatever `lastId` says. An older state is taken back with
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
3. **optimize**: sews the parts in an order with fewer thread changes, when `fewerThreadChanges` is set. See below.
4. **finish**: locks the new ends of the thread and cuts it before long new jumps. See below.

Corrections are about the stitches of the objects, so they come before the order changes, and the finishing step has
the last word: a jump or a join from a correction gets its lock stitches too.

The result is what the canvas, the facts, the check and saving read. Validation is `DesignFiles.prepare` and
`DesignFiles.check` on that plan, so it sees what gets written.

The layers of a design live here:

| Layer | Place in the document |
|---|---|
| design as read | `ImportedDesign.source`, never changed |
| changed threads | `ImportedDesign.threads` |
| fixes | `Document.fixes`, above the threads |

Resetting the threads empties `threads` of every object and leaves the fixes. Taking back a fix removes the last one.

## Fewer thread changes

`fewerThreadChanges` is off for a design that was opened, so a design that nobody changed goes out as the file says.
With it off the step returns what it got.

Only parts that lie completely apart change places. A part is a block. `Groups` takes the convex hull of each part's
stitches, with the way to them, and widens it by `GROUP_MARGIN_MM` (3 mm). Parts whose widened hulls touch are one
group, a group has the hull of all its parts, and groups that touch become one, until no two do. Inside of a group the
order of the file stays.

That this is safe: everything that a part sews, shuts in or covers is inside of the convex hull of its group, and the
widened hulls of two groups have no point in common. So nothing of one group can lie on, under or inside of anything of
another, whatever its outlines are made of, and their order to each other can't be seen. What no rule about stitches can
know is fabric that a person lays down and trims later, which is larger than its outline, and the section says so.

This saves little inside of one compact design and most for several designs side by side.

`Optimize` then takes the earliest ready part with the thread in the needle, or else the thread that lets the most
parts be sewn before the next change. This order is taken only when it beats the first order with just the neighbors
joined. When neither saves a thread change, the plan is returned as it was. In a new order, a part behind the same part
as before stays exactly as it was, also when it begins with a stitch and so is sewn from where the needle is. That keeps
the points of the file, and a DST file keeps sewing its way to such a part. A part with the same thread that begins
within `LOCK_JUMP_MM` of where the one before ends is sewn on to. Any other with a new neighbor, or joined to the part
before, gets a jump to its first stitch (`Travel`), and a trim goes after the last stitch before it. So nothing longer
is sewn across. Parts without stitches are looked past. Stitches keep their order inside of their part, and blocks and
origins move together.

`Stops` finds the stops that may be there on purpose, mostly for appliqué: two parts that follow each other with the
same thread in the file as it was read. Such parts stay apart, and no part of any object moves across the place between
them. In a DST file, or a file whose parts got placeholder threads, that holds for every stop. Changed threads don't
count. `Correct` skips `JoinSameThread` while the switch is on, because a part that was joined first could only move as
one. The optimize step joins neighbors itself, and with that fix it also joins across the stops, which the person asked
for. The parts still stay on their side of them.

## Locks and trims

`Finish` only touches new ends of the thread. It works between two stitches that follow each other in the plan. The way
between them is new when

* they come from different objects,
* they come from two source blocks that didn't follow each other in the file (blocks without stitches don't count), or
  that are one block now,
* or a step gave the needle a new way there: a jump that "Split the long stitches" made, or a part that the optimize step
  moved or cut.

In a layout of several designs the first and the last stitch of the plan are new ends too. With one design they are only
when another part now holds them. A jump in front of the first stitch of the plan doesn't count.

The thread ends at a new way when the thread changes there, when it is cut, or when the needle's way is longer than
`LOCK_JUMP_MM`. Both sides then get a lock, unless they have one. A way longer than `TRIM_JUMP_MM` also gets a trim,
and a jump when there is none. Everything else stays, so one design that nothing combined, reordered, joined or split
gives the very plan that the steps before made, however it is moved, turned or scaled.

**The lock** is four stitches: from the end to a point `LOCK_STITCH_MM` along the line and back, twice. The point is
between two needle points of the line, so it stays inside of what the line sews, and so inside of the field. A line that
never gets `SHORTEST_LOCK_STITCH_MM` from its end can't be locked. A line with less than `TIE_OFF_REACH_MM` of thread
gets one lock for both ends.

**An end is locked already** (`Locks.locked`) when four stitches go back over themselves: they end in the very hole
that they started in, the third ends where the first did, each is at most `LONGEST_LOCK_STITCH_MM` long and not of no
length, and the first begins within `TIE_OFF_REACH_MM` of thread from the end. That finds our own lock, a half stitch
back and forth, two steps out and back, and several tiny stitches on the spot. A satin moves on with each row and a
line of short stitches only goes forward, so neither is taken for a lock. A triangle, a star or a single back stitch
is not recognized and gets a second lock: **an end that may be open gets one.**

**Lines.** A lock is sewn along a line, which ends at a thread change, a trim or a jump longer than `LOCK_JUMP_MM`. A
line too small for a lock hands it on to the line that a jump leads to.

**Short stitches.** The check and "Merge the short stitches" measure a line as it was without the locks that the
finishing added: each block says where they are (`StitchBlock.locks`). A block also says where the thread sews on into
another part (`StitchBlock.sewnOn`), and a line ends there for the check, as it does in the design alone. No file holds
either list. "Merge the short stitches" keeps the lock at each end of a line.

**Short stitches in a file.** Without the marks, an added lock takes up `TIE_OFF_REACH_MM`, so a tie off of the design
behind it would count. Where a line begins or ends as an added lock does (from the end to one other hole and back,
twice, with stitches of `SHORTEST_LOCK_STITCH_MM` to `LOCK_STITCH_MM` plus rounding), the first run of short stitches
that starts within `TIE_OFF_REACH_MM` behind it ties the thread off too, if it has at most
`TIE_OFF_STITCHES_BEHIND_A_LOCK` stitches and none under `SHORTEST_TIE_OFF_STITCH_MM`. So at each locked end at most
three short stitches go unreported. A longer lump, one of 0.1 mm steps or of no length, and every line that doesn't
begin or end that way are counted as they are. A design whose own tie off is longer than that can still get the warning
once it is opened from a file.

**Sewing on.** With fewer thread changes, a part that begins within `LOCK_JUMP_MM` of where the one before with the same
thread ends is sewn on to, without a jump, a trim or a lock.

When the machine wouldn't take the added stitches, the ends behind the longest ways are locked first. The start and the
end of the sewing and thread changes count as the longest. The others stay open and are counted, and the tab Check warns
of them. That doesn't stop a save. An end that nothing can be sewn along, such as a single needle point, isn't counted.
`Stitched.finishing` holds the numbers. `Stitched.reordered` says whether "Fewer thread changes" changed the order, and
`PlanChain.runWithoutFinishing` is for who only asks about the order and the thread changes.

`Stitched.traces` says for each stitch which source block it comes from and whether a step gave it a new way. It is only
filled for documents that the finishing concerns. Fixes and the optimize step keep it up to date. A step that adds,
removes or reorders stitches has to do that too.

`PlanChain.runPartOfLayout` gives some designs of a layout the locks that they have beside the others, for the pictures
of a drag. A plan of several designs is worked out in the background once it has more than `QUICK_STITCHES` stitches,
also when nothing is moved.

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
exact shape. It differs the same way wherever the object is: `Transform` adds up the middle, the way from it and the
move in whole nanometers, so a move never changes the written shape or size, and half a step rounds up.

### Limits

A document holds a scale from 0.1 to 10 and a move of up to 10 m, and `Transform` refuses the rest with an
`IllegalArgumentException`. These only keep nonsense out. **Arranging** has to add the limits for a person, as values in
`StartingValues`: the smallest and the largest scale, with a warning about the density, and how far an object may be
dragged or typed. It has to keep handles and number fields inside them, so that the exception is never reached.

## Several objects

An object is a design in the hoop. `Document.add` and `copy` put one at the end of the sewing order, `without` takes
one out, `moved` gives it another place, and `withTransforms` moves, turns, mirrors and scales several at once. A copy
shares its file and its stitches in memory, and a project stores the bytes once.

Changed threads belong to a block of one object, so they stay with it. Fixes are about the whole plan:

| Fix | Goes when |
|---|---|
| `FitInField` | a transform changes, or an object is added or taken out. It would put everything back into the middle, and hide the finding "outside of the field". After a turn or another scale its name could be wrong too |
| `JoinSameThread` | an object is added, taken out or changes its place in the order. It would join parts across places that nobody saw, and could take away a stop that a new object needs |
| the others | never. Each changes parts or stitches on their own, also those of a new object, and the list of fixes says so |

## In the app

`DesignViewModel` holds the document and publishes the plan. A plan that needs no work on its points, or has at most
`QUICK_STITCHES` stitches, is worked out at once. A plan with fewer thread changes is worked out at once only for a small design, see below. A larger one is worked out in the background:
`workingProperty` is true, the old plan stays on screen, and nothing can be saved, sent or fixed until the new one is
there. While one plan is worked out, no other one starts, and after it only the newest, so the changes of a drag don't
pile up work. An older result never replaces a newer one. A change whose plan can't be worked out is taken back, and the
changes before it stay.

### Designs stay where they are shown

"Fit into the field" moves and shrinks what the transforms make. Changing a transform, or adding or taking out a design,
takes that fix back, so the same step gives every design the transform that keeps it where it is shown
(`Arrangement.keeping` and `DesignViewModel.keepPlaces`). For that the places have to be known: while the fix is applied,
the plan and the outlines are worked out at once, also for large designs. With "Fewer thread changes" and 100,000
stitches that can hold the window for about 0.2 s.

A design that was not named by a change stays within 0.2 mm. The rounding after "shrink to fit" can shift one by up to
0.17 mm, which is accepted. `NothingJumpsTest` checks it in random order, with a background that it runs when it likes.

## Undo and redo

* Every change goes through `DesignViewModel.change` with a name, which the Edit menu shows. A document that equals the
  one that is there is no step. Opening a design empties the history. `add` puts design files into the open document
  as one step, and keeps the history and the project file.
* `History` keeps documents, never plans. A step that is undone or redone goes through the same path as a change, with
  `backTo`, so its plan is worked out again.
* Each change that waits for its plan holds the history that belongs to it. When a plan fails, document and history go
  back together, so a failed change, undo or redo leaves everything as it was.
* A drag is one step through `beginGesture(name)`, which gives a `Gesture` with `transform`, `change`, `end` and
  `cancel`. `transform` counts from the state before the gesture, so a drag back to the start leaves no step. Any other
  change, undo, redo or another design ends it, and from then on it does nothing. When the change it
  began with is taken back, it starts from what is left.
* `History.bytes` estimates what only the history holds: thread maps, fixes, and the sources and file bytes of objects
  that the shown document no longer has. Above 64 MB the oldest steps go, and the newest always stays.
* The selected block follows its `Stitched.origins` to the new plan. When no block has the same ones, nothing is
  selected.
* Beside the selected block there is a set of picked objects. Selecting a block picks its objects, and picking objects
  lets go a selected block that belongs to none of them. An object that is gone isn't picked anymore. Undo and redo
  never pick anything.
* `markSaved(document)` takes note of a save of the whole document. `saved` takes note of a design file, which holds a
  plan.

## For what comes next

### Arranging (#22)

Number fields have to stay inside the limits for a person, see "Limits" above, so that `Transform` never refuses a
value. The hoop moves a picture during a drag and calls `Gesture.transform` once, when the drag ends.

`app.arrange.Outlines` publishes the designs as `Placed`. While the fix "fit into the field" is applied, the plan lies
elsewhere than the transforms say. `Outlines` then publishes the transforms that match the picture, and
`Arrangement.keeping` adds them to a change, because every change of a transform takes back that fix. So the other
designs stay where they are.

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

The finishing of a layout takes about 14 ms for 100,000 stitches, measured once on the same PC.

The times don't include the check and the drawing that follow. A design of 20,000 stitches turned by 17 degrees took
under 1 ms, which is why plans of that size are worked out at once.

With `fewerThreadChanges`, 255 parts and 100,000 stitches took 0.1 to 0.17 s on four processors, and 1,000 parts about
the same. An order is found at once for up to `QUICK_ORDER_PARTS` parts and `QUICK_ORDER_STITCHES` stitches, and in the
background for anything larger.

## Arranging: the math

The package `engine.arrange` works out everything about placing designs without a window. Its functions take designs
as `Placed` (an `Outline` and a `Transform`) and return new transforms.

* **Outline.** The convex hull of the stitches as read, and a second one with the jumps, are worked out once. A
  transform moves only their corners, the same way the generate step does. Whether a design fits the field asks the
  hull with the jumps, as the check before saving does.
* **Written and typed values.** Aligning, snapping, fitting and the field check measure the written design in whole
  steps of 0.1 mm. A size that is shown is that of the written design, everywhere. Positions and typed values
  (`Values`) are not rounded to steps, so the file can differ from a position by up to 0.1 mm. A typed size in whole
  steps is written as typed.
* **Little drift.** Moves are made in whole steps, and scales are kept in millionths. Each scaling rounds the move to
  a micrometer to keep its fixed point. These can add up: after some hundred scalings a point that should have stayed
  can be a few hundredths of a millimeter away.
* **A click changes nothing.** A drag that ends where it began gives back the transform from its start.
* **Distribute** spaces designs side by side between the outer two. When they don't fit there, nothing changes, and
  `Align.canDistribute` says so beforehand.
* **Fit to the hoop** scales several designs like one picture. Each is then rounded to steps on its own, so designs
  that touched can overlap by up to 0.2 mm.
* **Limits.** A person may set a scale from 0.2 to 5 and move 2 m. The values and the two warning levels for the
  density are in `StartingValues`, well inside what `Transform` takes.
* **Typed edges.** An edge that is typed in whole steps is written at that step. A position between two steps, as most
  values in inches are, reads back as typed while the file holds it to within 0.1 mm. A size reads back as the file
  holds it.
