---
status: needs-decision
priority: P1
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
- **Nothing an item points at is removed before it lands**: its stream's local branch, and `refs/landing/failed/<id>`,
  are kept while the item is on main, since only main is pushed; a retired stream's worktree goes, its branch stays.
- **One stream an item at a time**: `stream:` names one branch; a second stream means splitting the item.
- **Triage**: a session started for a failure triages it; a bug that needs no human it fixes - design, code, inspect,
  resubmit - with `designer` first where it touches shared state (CLAUDE.md, design before build); a change that
  reworks the code wholesale writes its question in the item and waits for the operator. The policy decides what a
  triage does; the cap below bounds how often: two submissions that fail, and the item goes back to design or to the
  operator, never a third.
- **Dispatched sessions run in auto mode.**
- **A question for the operator** is written in the item (`needs-decision`); the answer starts a new session. While any
  question waits unanswered, on any item, no new session is started ("if I'm not responding, we don't open more
  sessions"); what comes up meanwhile waits in its item.
- Status-only landings queue behind a running verify (cheap once the queued exemption lands, unhurried until
  batching, whose commit 3 here needs: backlog/landing-batches.md).

### The operator's decisions still open
1. **Who accepts in the field**: the watch, deleting the item when every measure is mechanical and met for its window,
   the operator where a measure is a judgement (recommended); or the operator for every item.
2. **"Retiring a stream" and `land --detach`**: a stream ends at submission, the landing of an item whose record passed
   the check being the dispatcher's, not the stream's; `land` gains `--detach`, queueing and returning at once. Or the
   stream waits in `land` and reports, never acting on a failure.
3. **How a dispatched session starts.** A desktop-app scheduled task is the one way found whose runs are sessions in
   the app's list that the operator can open, answer and steer: it runs only on its schedule or "Run now" while the
   app is open, never fired from outside. Recommended: a recurring task (about one a verify) whose fixed prompt runs a
   plain command (`objective dispatch --next`) that applies the dispatcher's rows with no model and prints nothing or
   one brief; the run does that brief itself. A spike first: a manual task's run appears in the list, can be typed into
   mid-run, uses the mode set, and a run ended on a question can be taken up later. Alternatives: `claude -p` from
   Windows Task Scheduler (headless, not in the app's list, a prompt denied not held); an interactive `claude "<brief>"`
   in a terminal with `/remote-control`; cloud routines are out (a fresh clone, no local files). One launcher and one
   cap serve this and the garrison detectors: backlog/watches.md, the design's section 11 decision 3 ("How a session
   starts"), which recommends an OS launcher starting a headless session; what was found here - only a desktop-app
   scheduled task's runs are sessions in the app's list - bears on that one decision, taken once for both.
4. **Caps**: sessions at once and a day, shared with the watches (theirs: one at a time, eight a day).
5. **Where the check runs**: `commit.sh` now, a bounce in the integrator later (recommended).
6. **The code's home**: a module of its own, `objectives` (recommended: the queue starts no session); or commands
   inside `landing`.

### The lifecycle
| From - to | Moved by | Written into the item |
|---|---|---|
| proposed/ready - in-progress | operator and the first session | `stream:`; numbered Done when; In the field; the operator's words, dated |
| in-progress (design, build, prove, review) | the stream | Design; Proven; History |
| submit | the stream: the check, then `land` | History: submission n, from <sha>; the commit sets `status: landed` |
| failed, the first time | a triage session | History: the failure, its classes, cause, the reproduce line; the fix resubmitted |
| failed, the second time | a triage session that only diagnoses | History; `status: rework` or `needs-decision` with `returns-to:` |
| bounced | a session that rebases and resubmits; not counted | History |
| a question | any session | Questions: options, recommendation, `returns-to:`, empty `answer:` |
| answered | a session the operator speaks to writes the answer, verbatim and dated | the answer; then `returns-to` is started |
| landed, deployed | computed from `runs.log` | nothing |
| landed - deleted | the field shows it (decision 1) | the evidence in the commit's message |
| landed - rework | the watch: a revert threshold met, `git revert` through the queue | History: the lines it rests on, the revert |
| rework - in-progress | a design session | as the first row |

Queued, verifying, failed and deployed are computed from the queue and `runs.log`, never stored in the item. Never a
third submission after two failures: the cap is a retry that changes something.

### The item's new sections and states
`in-progress` gains `stream:`; `status:` gains `landed` and `rework`; `blocked` stays as it is; deleted is accepted.
The dispatcher acts only on an item in the new form (a `stream:`, or a `Backlog-Item:` naming it, or a `## Questions`
entry): today's items, `in-progress` or `needs-decision` in the old form, start nothing and hold nothing.
- `## Done when`, numbered.
- `## In the field`: Signal | Read from | Expect | Window | Revert when. Read from a telemetry query, a log tag or a
  `GET /status` field. "none: why" for an item with nothing to see in the field, which is then deleted at landing.
- `## Proven`: per Done-when number, the test or simulation by name, or "not proven: why, and what would".
- `## Design`: the decisions taken and the design itself (docs/conventions.md, "Docs").
- `## Questions`: numbered, each with options, recommendation, `returns-to:` and `answer:`.
- `## History`: appended only, dated, one entry an event.

### The check before `land`
The message carries `Backlog-Item:`; Done when is numbered; In the field has a full row and a revert threshold, or
"none: why"; Proven covers every Done-when number; History has this submission; no Question is unanswered; the item is
`landed` in the diff, `in-progress` for a step that doesn't finish it, or deleted when its In the field is "none: why"; nothing it points at is outside the repo;
History's old lines are a prefix of the new. Pure (`Handoff.missing`); whether a stranger could resume from it is a
claim given to `equivalence-reviewer` with the diff.

### Cleaning out the backlog
| Item | Deleted | By |
|---|---|---|
| No field measure (refactor, docs, tooling) | in the landing commit, as today | the stream |
| A field measure | at acceptance, at its window's end | decision 1 |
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

### Changes to the rules, as text to approve when built
- "Every commit closes its loop": an item whose code a commit finishes is moved to `landed` with what it proved and how
  the field will show it, and deleted only when the field has shown it; one with no field measure is deleted then.
- backlog/README.md: the sections above, and a Lifecycle section holding the table above as its one home.
- docs/conventions.md, "Docs" ("Landing a backlog item deletes its file") and "Before every commit" ("an item the
  change finished is deleted"): moved to `landed`, deleted when the field accepts it.
- "Retiring a stream" (decision 2); docs/development-lifecycle.md, "When it fails", pointing at the lifecycle; CLAUDE.md's
  "one task a session" gaining "or a dispatcher's brief for an item's next stage".
- docs/watches/garrison.md, step 8: every `landed` item whose commit the running build holds is read against its In the
  field rows; step 9 writes the verdict into the item.

### Commits
| # | Commit | Size |
|---|---|---|
| 0 | The rule changes above, the item format; triage started by hand from the item | docs only |
| 1-2 | The item's codec and `Handoff.missing`; `commit.sh` runs the check on a `Backlog-Item:` message | ~470 + tests |
| 3 | `landing`: `land --detach`, `state --json` with each entry's `Backlog-Item:` | ~150, with or after batching |
| 4-5 | The dispatcher's rows, pure, then its shell in shadow: briefs and a digest, no session | ~700 |
| 6 | `Observation.due` and the watch's step 8 | ~100 + docs |
| 7 | The launcher, after the spike and decision 3 | ~100 |
Start small: commit 0, with triage started by hand, then the check once the form settles, and the dispatcher once a few
failures have shown what a triage session needs (each part of a harness encodes an assumption about what the model
can't do).
