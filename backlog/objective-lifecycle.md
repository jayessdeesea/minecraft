---
status: in-progress
priority: P1
stream: claude/recursing-solomon-408615
---

# A backlog item carries its work from agreement to the field, across sessions

## Why
The operator (2026-11-28): "We might have an objective, like add a feature, but there is a lifecycle to the objective.
Like we agree to the feature, the ai will run through design/code/inspect, then submit to the build queue. But if the
verify in the build queue fails, there is a need to dig into why and I'm unclear who would orchestrate. My feelings are
that original session is done after the job submission and the job build system should spin up a new session that will
debug, wait for the human to answer questions (if necessary), then rebase and design/code/inspect, and re submit to the
job queue. Once the job is completed and deployed, there might be a new session to observe the new feature in prod and
fix it (if necessary). If this is right, then we are missing some context that we would need to forward along with the
original feature, like metrics for success, how do we know it works, etc."

Today the context of a piece of work lives in the session that did it, and goes when the session is retired; a failed
landing goes back to a session that has to sit waiting in `land`; nothing says how the field will show the work works.

## Done when
- A fresh session given only an item's path, at the commit it was submitted from, can resume it.
- A failed landing for an item is triaged by a session started from the item, with no session left waiting on `land`.
- The garrison watch reads every landed item's field measure over its window and says met, or reverts.
- An item is deleted when the field has shown it works, or in the landing commit when it has no field measure.

## Notes

### Decided (operator, 2026-11-28)
- **The record is the backlog item**, in git. Durable means in git: local branches and refs count; only main is pushed.
- **A commit names its items by trailer**, one line an item, the key repeated: `Backlog-Item: backlog/foo.md`. Read with
  `git log --format='%(trailers:key=Backlog-Item,valueonly)'`; the item at any commit is `git show <sha>:<path>`, so a
  deleted item stays reachable.
- **Markdown** stays the item's form; a mechanical check guards it (below).
- **A batch is a stack of commits**, each its own entry with its own trailers (backlog/landing-batches.md); a commit
  carries two trailers only when one change advances two items.
- **Nothing an item points at is removed before it is deleted**: its stream's local branch, and `refs/landing/failed/<id>`,
  are kept while the item is on main, since only main is pushed; a retired stream's worktree goes, its branch stays.
- **One stream an item at a time**: `stream:` names one branch; a second stream means splitting the item.
- **Triage**: a session started for a failure triages it; a bug that needs no human it fixes - design, code, inspect,
  resubmit - with `designer` first where it touches shared state (CLAUDE.md, design before build); a change that
  reworks the code wholesale writes its question in the item and waits for the operator. The policy decides what a
  triage does; a cap on submissions bounds how often: two submissions that fail, and the item goes back to design or to the
  operator, never a third.
- **Dispatched sessions run in auto mode.**
- **Acceptance in the field**: the watch deletes a `landed` item itself when every In the field row is mechanical
  and met over its window; where a measure is a judgement, it writes its verdict and the operator accepts.
- **A stream ends at submission**: `land` gains `--detach`, queueing and returning at once; a landing of an item whose
  record passed the check is the dispatcher's, not the stream's ("Retiring a stream" gains that exception when
  `--detach` exists).
- **One cap for dispatched sessions and the watches' sessions**, the detector design's (backlog/watches.md, its
  decision 4): one at a time, 30 minutes apart, eight a day, two of them reserved for a PAGE (which skips the spacing,
  not the cap). A launcher run that finds no brief is not one of them.
- **The check before `land`** runs in `commit.sh` now, and the integrator bounces for it once the form has settled.
- **The code is a module of its own, `objectives`**, depending on no other module, so the queue starts no session.
- **The launcher is a desktop-app scheduled task**, for the dispatcher and the garrison detectors both (backlog/watches.md):
  a recurring task, about one a verify, whose fixed prompt runs a plain command (`objective dispatch --next`) that
  applies the dispatcher's rows with no model and prints nothing or one brief; the run does that brief itself. It runs
  only while the app is open, never fired from outside. The spike that settled it (the manual task `dispatch-spike`): a
  run is a session the operator opens from Scheduled, answers and steers; it runs in the mode the task was saved in,
  auto; it has no AskUserQuestion, so a question goes into the item and the run ends; and it opens in the main
  checkout, so a run's brief starts by making its own worktree.
- **A question for the operator** is written in the item (`needs-decision`); the answer starts a new session. While any
  question waits unanswered, on any item, no new session is started ("if I'm not responding, we don't open more
  sessions"); what comes up meanwhile waits in its item.
- Status-only landings queue behind a running verify (cheap with the exemption, unhurried until
  batching, whose commit 3 here needs: backlog/landing-batches.md).

### The lifecycle and the item's form
In backlog/README.md ("Item format", "Lifecycle"), their one home. The dispatcher acts only on an item in that form
(a `stream:`, a `Backlog-Item:` naming it, or a Questions entry): an item in the older form starts nothing and holds
nothing.

### The check before `land`
The message carries `Backlog-Item:`; Done when is numbered; In the field has a full row and a revert threshold, or
"none: why"; Proven covers every Done-when number; History has this submission; no Question is unanswered; the item is
`landed` in the diff, `in-progress` for a step that doesn't finish it, deleted when its In the field is "none: why", or deleted at acceptance; nothing it points at is outside the repo;
History's old lines are a prefix of the new. Pure (`Handoff.missing`); whether a stranger could resume from it is a
claim given to `equivalence-reviewer` with the diff.

### Cleaning out the backlog
| Item | Deleted | By |
|---|---|---|
| No field measure (refactor, docs, tooling) | in the landing commit, as today | the stream |
| A field measure | at its window's end | the watch when every row is mechanical and met, else the operator |
| `landed`, twice its window gone, no verdict | named in the digest: the watch isn't measuring it | the dispatcher or the backlog pass |
| Obsolete or overtaken | at a backlog pass, as today | that pass |

What stays true has moved to `docs/` at landing, so a `landed` item holds only its field measure and history.

### The dispatcher's rows
No model; under a file lock; before any start it creates `refs/dispatch/<key>` create-only, the key the event - the failed or bounced `Landing-Id` (one start
for an entry naming two items), an item's rework count, an item's question number - so one event never starts two
sessions.

| Item on main | Queue or field | Answer |
|---|---|---|
| in-progress | nothing failed | nothing |
| in-progress | its entry failed, the first time | start triage: fix and resubmit |
| in-progress | failed, the second time | start triage: diagnose and hand back |
| in-progress | bounced | start a rebase; the third running is said, not started |
| in-progress | its entries bounced twice running, the two naming a path in common (a resubmission is a new id; the item joins them) | say it once: that file is the fault, not the entry; then the rebase |
| — | a bounced entry with no `Backlog-Item:` | nothing: its stream's, as today |
| any | the queue halted | start nothing; say it once |
| landed or gone | an entry failed for it | nothing: main wins |
| — | a failed entry with no `Backlog-Item:` | nothing: its stream's, as today |
| — | an innocent member of a failed batch | nothing: it isn't failed |
| landed | deployed, inside its window | nothing: the watch's |
| landed | twice the window gone, no verdict | say: is the watch running? |
| rework | a new key | start design |
| needs-decision | unanswered | nothing, and no other start while it waits |
| needs-decision | answered | start `returns-to` |
| any start | over the cap, or a question waiting | hold, oldest first when room comes |
| a key already started | nothing moved in 3 hours | say so; never a second start |
| in-progress | failed a third time | say: over the cap, the operator's (should be unreachable) |
| in-progress | withdrawn | say |
| landed | the running build lacks it 12 hours on | say |
| in-progress | its stream's branch unmoved 48 hours, no entry | say: stale |
| two items | each at a start | two starts |

The 3-hour, 12-hour, 48-hour and twice-the-window thresholds are guesses until a shadow period says.

### What the dispatcher and triage need from elsewhere
- From `landing`: `land --detach`; `state --json` and a list of entries, each with its state, reason, culprit,
  failing classes, reproduce line, the main it was built on and its `Backlog-Item:` values, so the dispatcher reads no
  journal itself (the codec is strict; two readers would skew).
- Verify logs stay with what runs; the triage session copies the durable part - classes, the assertion's text, the
  reproduce line, main's sha - into History.
- Landing the item alone from a stream that holds code (`tools/ops/record.sh <item> <message>`, a temporary worktree
  at origin/main): `commit.sh` squashes the whole branch, and a hand-back, a question and rework each need it.
- A stream still waiting in `land` never acts on its exit 1: the failure is the dispatcher's.

### Risks
- A stale branch's own `commit.sh` skips the check, until the integrator bounces for it.
- A field window must sit within the telemetry store's retention.
- A new module needs its place in `ArchitectureTest.MODULES` and purity rules like `landing`'s.

### Changes to the rules still to make
- "Retiring a stream", with `land --detach`.
- CLAUDE.md's "one task a session" gaining "or a dispatcher's brief for an item's next stage", with the dispatcher.

### Commits
| # | Commit | Size |
|---|---|---|
| 1-2 | The item's codec and `Handoff.missing`; `commit.sh` runs the check on a `Backlog-Item:` message | ~470 + tests |
| 3 | `landing`: `land --detach`, `state --json` with each entry's `Backlog-Item:` | ~150, with or after batching |
| 4-5 | The dispatcher's rows, pure, then its shell in shadow: briefs and a digest, no session | ~700 |
| 6 | `Observation.due`: which landed items step 8 reads, and their windows | ~100 |
| 7 | The launcher: the recurring scheduled task and its fixed prompt | ~100 |
Commit 0, the form and the rules with triage started by hand, is on main (2026-11-28). Then the check once the form settles, and the dispatcher once a few
failures have shown what a triage session needs (each part of a harness encodes an assumption about what the model
can't do).

## History
- 2026-11-28 agreed; the form and the rules (commit 0) on main.
- 2026-11-29 taken up by claude/recursing-solomon-408615 for commits 1-3; designed, the operator's decisions taken
  (CommonMark; hand-backs allowed with a reduced check; `--detach` exits 0; its own installed jar; four landings).
- 2026-11-29 commit 1 (the objectives module: codec and Handoff, pure) submission 1, from 4f2cbd9f
- 2026-11-29 commit 1 back to design after review round 2 (hand-back History blocks unchecked, path patterns leaking
  both ways); redesigned, the operator's decisions taken.
- 2026-11-29 the full check's redesign reviewed (round 1): 14 findings; the operator's "Shrink it, detach first":
  the full check held on `held/objective-check-full`, the check cut to `commit.sh`'s one rule, `--detach` first.
- 2026-11-29 commit 3a (`land --detach`) submission 1, reviewed (round 1: 9 findings, 5 fixed, 1 to the check's commit).
- 2026-11-29 commit 3a bounced (CONFLICT, `tools/ops/commit.sh`: main moved its report to `due.sh`); rebased, submitted again.
