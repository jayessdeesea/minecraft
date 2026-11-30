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
1. A fresh session given only an item's path, at the commit it was submitted from, can resume it.
2. A failed landing for an item is triaged by a session started from the item, with no session left waiting on `land`.
3. The garrison watch reads every landed item's field measure over its window and says met, or reverts.
4. An item is deleted when the field has shown it works, or in the landing commit when it has no field measure.
5. `commit.sh` refuses a landing whose `Backlog-Item:` names no item at the commit, or one whose front matter has no
   lifecycle `status:` (and, in-progress, no `stream:`), saying which; a message with no `Backlog-Item:` is as it was.
6. `land --detach` queues and returns at once, and `landing state --json` gives each entry's state, culprit, reproduce
   line, base and `Backlog-Item:` values.

## In the field
| Signal | Read from | Expect | Window | Revert when |
|---|---|---|---|---|
| A landing naming an item is checked before it is queued | the stream's `commit.sh` output | nothing from the check and then `queued`, or its 7 naming what is wrong | the first landings naming an item after the check lands | a fit item refused, or a misfit one queued |
| A detached landing settles with no waiter | `landing state --json` | the entry `LANDED` or `FAILED` with its items | the first `--detach` after commit 3a's install | a detached entry left unsettled past a verify |
| The journal reads whole after the settle records gain items | `landing audit` | exit 0 | a day after commit 3b's install | a `JournalFormatException` |

## Proven
1. not proven: needs the dispatcher (commits 4-7) and a triage run from an item.
2. not proven: needs the dispatcher.
3. not proven: needs `Observation.due` (commit 6).
4. not proven: needs the watch's acceptance and the dispatcher.
5. proven: `ScriptsTest.commitShChecksTheItemsItsMessageNames`, `commitShTakesAnItemTheChangeDeletes`,
   `commitShChecksEachItemNamed`, `commitShRefusesABacklogItemLineThatIsNoTrailer`, `commitShDetachesOnlyAMessageNamingItsItem`.
6. proven: `land --detach` by `LandArgsTest` and `QueueTest`'s detached rows (3a); `state --json` by `StateViewTest`
   (V1-V15, the view and its JSON form), `StateJsonTest` (items from the request, main's commit and the settle record;
   a malformed bounce naming none; a torn last line; stdout JSON only, an error on stderr and 6) and
   `JournalCodecTest.theSettleLinesItems` (3b).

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
Today's check is `commit.sh`'s one rule (docs/conventions.md, "Landing a change"): each `Backlog-Item:` names an item
under `backlog/` at the commit, its front matter a lifecycle `status:` and, in-progress, a `stream:` (operator,
2026-11-29: "Shrink it, detach first", after three review rounds of 12, 8 and 14 findings on a form not yet settled).
The fuller check below, built as the `objectives` module, is held on the local branch `held/objective-check-full`
(the redesigned codec and `Handoff`, its last review's code fixes in, docs not) and waits until a few real triage
hand-overs have shown what a triage session needs. The fuller check: the message carries `Backlog-Item:`; Done when is numbered; In the field has a full row and a revert threshold, or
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
- `state --json` reads an entry `VERIFYING`, though nothing verifies, when its batch was ended by a fault that does not
  take it up again: after the entry's own fault (a verify's cap, main moving under its push) until the next pass or run
  forms it again; after the integrator's (a batch of one's fault, a verify with no result) through the back-off or the
  halt. Whether a batch resumes is `Integrator.resumes`', over main and the policy, not the
  journal's alone (`StateViewTest.aBatchOfOneEndedByAFaultReadsVerifying` pins it). The dispatcher reads such an entry
  as still in the queue's hands, which it is.
- Items on main already in-progress with no `stream:` (base-of-influence, sites, soldier-state-machine)
  are refused the next time a landing names them, until their front matter is set.
- The shrunk check's edges, left as the review found them: an item added and then removed with `rm`, never at HEAD,
  passes as a deletion; `git rm --cached` with the file kept is refused as untracked; `status: ready#x`, an unbalanced
  quote and a repeated `status:` take the first word.
- A field window must sit within the telemetry store's retention.
- The full check, when taken up from its held branch, needs `ArchitectureTest.MODULES` and purity rules like
  `landing`'s, and its last review round's 14 findings settled (held there; round 2 of 2 not yet run).
- A History line's `from <sha>` names a stream commit that the landing's squash leaves reachable only from the
  reflog and the `Landing-Source:` trailer; pinning it (`refs/landing/source/<id>`) is a landing follow-up.

### Changes to the rules still to make
- CLAUDE.md's "one task a session" gaining "or a dispatcher's brief for an item's next stage", with the dispatcher.

### Design: commits 1-3 (designer, 2026-11-29, on 0fdca014; the operator's decisions taken 2026-11-29)
Three landings: `land --detach` (3a, landed), the shrunk check in `commit.sh` (1-2 shrunk), then `state --json` (3b, built). The
`objectives` module, `objective check` and its installer below are the held full check's design, not built on main.

**`objectives`** (package `io.github.jayessdeesea.minecraft.objectives`, its shell in `.objectives.shell`), depending on
no module and none on it but `app`'s tests (for ArchUnit). Pure value types:
`ItemPath` (`backlog/<slug>.md`, slug `[a-z0-9]+(-[a-z0-9]+)*`, never README); `Status` (the seven words);
`FrontMatter(status, priority?, stream?, dependsOn, doctrine?)`; `Numbered(n, text)`; `Field` sealed `None(why)` |
`Rows(header, rows)`, `Row(signal, readFrom, expect, window, revertWhen)`; `Proof(n, proven, text)`;
`Question(n, text, returnsTo?, answer?)`, `ReturnsTo {TRIAGE, DESIGN, BUILD}`; `Pointer(kind LINK|PATH|STREAM|COMMIT,
target, section)`; `Item(front, title, doneWhen, inTheField?, proven, questions, history, pointers, unread)` - a History
entry a bullet, continuation lines joined, whitespace collapsed; `unread` what was there but not in the form.
`ItemCodec.read(markdown)` reads only (sessions write Markdown), through CommonMark for Java with its tables extension, the front matter handed raw by its YAML
front-matter extension to SnakeYAML, every scalar kept as text; it throws `ItemFormatException` only for no front matter, front matter that isn't YAML (in the YAML reader's
words) or gives a key twice, or an unknown `status:`, every other
deviation a line of `unread`. `ItemChange(onMain?, inChange?)` raw text; `Submission(message, trailerItems, items)`, the
trailer values as git parses them (`git interpret-trailers --parse --no-divider`, trailer parsing's one home).
`Missing(item?, rule, said)`, `Rule {TRAILER, EXISTS, FORM, DISPOSITION, DONE_WHEN, IN_THE_FIELD, PROVEN, HISTORY,
QUESTIONS, STREAM, POINTER, HISTORY_PREFIX}`. No state, no clock.

`Handoff.questions(Submission) -> List<Pointer>` (what the shell looks up: relative link targets, the `stream:` branch,
each new History line's `from <sha>`), then `Handoff.missing(Submission, Set<Pointer> present) -> List<Missing>`, empty
= fit. Disposition by the two statuses:

| On main | In the change | Checked |
|---|---|---|
| any or absent | `in-progress` | the change's text in full |
| any or absent | `landed` | in full; In the field must be rows |
| not `landed`, In the field `none: why` or no In the field (older form) | deleted | nothing more |
| not `landed`, field rows | deleted | `DISPOSITION`: `landed`, deleted at its verdict |
| `landed` | deleted | nothing: accepted, its evidence the message's prose |
| any | `needs-decision` | reduced: readable, a new History line, History a prefix, pointers, an open Question with `returns-to` |
| any | `rework` | reduced, as above, no open Question needed |
| any | `proposed`, `ready`, `blocked` | `DISPOSITION` |

The rules are backlog/README.md's "Item format"; the rows are `ItemCodecTest` and `HandoffTest`.

**`objective check <message file>`** (`objectives.shell.Objective`, from the stream's worktree): the trailers from git;
main's text by `git fetch -q --refmap= origin refs/heads/main` into the worktree's own `FETCH_HEAD` and `git show
FETCH_HEAD:<path>`; the change's text the working-tree file when `git ls-files --error-unmatch` knows it; the pointers
by `ls-files`, `rev-parse --verify refs/heads/<stream>`, `cat-file -e <sha>^{commit}`. Each `Missing` a line; exit 0
fit, 1 missing, 2 usage, 6 the check itself failed. Writes nothing, no lock. Installed as landing is:
`tools/ops/install-objectives.sh` builds `objectives` at origin/main offline in a temporary worktree, copies the shaded
jar to `objectives-<sha>.jar` in the objectives state directory, writes `objective.args` naming it (through a temp file moved into
place), prunes older jars; `--dry-run`, `OBJECTIVE_STATE`.

**`commit.sh`**: a message with a line `^Backlog-Item:` (the raw line, so a misplaced trailer still reaches H2) runs
`java @objective.args check` before `land.sh`: 0 goes on, 1 is commit.sh's exit 7 with nothing committed or queued,
anything else 6; not installed is 6. A message with no such line is unchanged. `--detach` with no `Backlog-Item:` is
usage, 2. The check sits in `commit.sh` only; the integrator bounces for it once the form has settled.

**`land --detach`** (3a): `LandArgs.parse` (`m.txt`, `--timeout <m>`, `--detach` in either order; `--detach` with
`--timeout`, a bad timeout, no file, two files: usage). Detached: queue, leave the waiter's mark unlocked
(`WaiterMark.leave`), one poke, exit 0 after `queued <id>` and `detached: landing state <id>`; a halted queue says so,
still 0; this worktree's last entry unsettled is 5 with nothing committed. The branch stays at its source. The audit's
"waiter gone" note is how a detached failure is seen until the dispatcher. `commit.sh` skips its landed report on
`--detach`.

**`state --json [<id>]`** (3b): `Failed`, `Bounced`, `Withdrawn` gain `items` (the request's `Backlog-Item` values, read
before `deleteRefs`), `@JsonInclude(NON_EMPTY)` so every line written before reads back character for character; a
format change, never rolled back past. `EntryView(id, submitted, state, detail?, named, culprit?, candidate?, builtOn?,
items)`, `Charge(batch, candidate, failing, reproduce)`, `QueueView(version 1, at, main, halted?, entries)` written by
Jackson through fixed DTOs. Items from `refs/queue/<id>` while queued or verifying, main's commit once landed, the
settle record after. The window: every unsettled entry and every one submitted within `Triage.KEEP_FAILED`.
`BatchView.reproduction` is the one home of the reproduce line and failing classes, read by the text view and the JSON.
Rows V1-V15: queued; verifying with its base and candidate; landed; a batch of 3 with the middle charged (culprit
whole, the others queued); a batch of one red naming no class (`VERIFY_SCOPE=build`); failed at the cap, no culprit;
bounced conflict with `named` and `builtOn` the last `SeenMain`; bounced malformed, no items; withdrawn; a flake
re-formed, no culprit; a settle record written before the change, no items; settled 15 days ago, absent; queued 15 days
ago unsettled, present; a halt; two trailers in order. `state --json` reads the journal without the lock, as `state
<id>` does: a half-written last line is a row. Stdout is JSON only; an error goes to stderr, 6. As built: `EntryView`
carries `reason` too (the dispatcher's list asks for it); an unsettled entry whose last batch is over reads `QUEUED`,
open `VERIFYING`; a malformed request's bounce reads no items (`BounceReason.readsItems`); the JSON's form is
docs/conventions.md's.

Risks: a stale branch's `commit.sh`, or a message without the trailer, is not checked; the installed objectives jar
can go stale silently (`commit.sh` notes it, comparing it with `git log -1 origin/main -- objectives`); items already
on main fail the next time a commit names them (no grandfathering).

### Commits
| # | Commit | Size |
|---|---|---|
| 1-2 | `commit.sh` checks a `Backlog-Item:` message's items (shrunk); the full check held | ~70 + tests |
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
- 2026-11-29 commit 3a landed f70441d5; the queue reinstalled as landing-f70441d5.jar, every question yes.
- 2026-11-29 commit 1-2 shrunk (`commit.sh` checks the items a message names) submission 1, reviewed.
- 2026-11-30 commit 1-2 shrunk landed 8fc3b638; the queue reinstalled, the audit clean (I7 skipped, integrator mid-step).
- 2026-11-30 commit 3b (`landing state --json`, settle records with `items`) submission 1, reviewed (round 1: 3
  plausible and 2 doc gaps, fixed or pinned; round 2: one wording fault, fixed).
