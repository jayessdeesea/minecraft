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
- **An answer is one event** (operator, 2026-11-30, the recommendations): an answer amended after its round is fully
  answered is not a new event - a session not yet started reads the latest text, and one already started is told by the
  operator in that session; a new round written already answered after the answer's session was started - its
  Questions differing from the revision before in their count or in a `returns-to` - is not an event but said
  (`ANSWER_TAKEN_UP`), as is the item set back to `needs-decision` after that start, a round being asked open; only the
  operator deletes a `refs/dispatch/*` ref, by hand, to let a start that never moved run again.
- **`record.sh` is named edits** (operator, 2026-12-01, "Named edits", then "Take all" on the design's eight
  decisions): `record.sh` is its own commit, 5b, and merges nothing. It applies named edits to main's copy as it is
  when run: `status:` and `stream:` set; History entries appended, one main already holds (whitespace collapsed,
  continuations joined) skipped; Questions or a Notes `###` subsection replaced only while main's still match the copy
  the caller read - `--read`, a main commit `record.sh show` printed, checked an ancestor of main; else exit 8. A whole
  item only when it has never been on main. It keeps no ref, writes nothing in the caller's worktree, and gives 5 while
  a request in `refs/queue/` names the item. It fetches main with `--refmap=`, as the briefs' worktree command now
  does: `origin/main` is the integrator's alone.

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
for an entry naming two items), an item's rework count, the commit that answered an item's round of Questions - so one
event never starts two sessions.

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
- Landing the item alone from a stream that holds code (`tools/ops/record.sh <item> <message> <edits...>`, a temporary
  worktree at main): `commit.sh` squashes the whole branch, and a hand-back, a question and rework each need it.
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

### Design: commits 4-7, the dispatcher (designer, 2026-11-30, on 2b872002; the operator's decisions taken 2026-11-30: the recommendations)
Where the decided design no longer fits main:
- The cap is the `launcher` module's (`SessionCap.admit`, the ledger `C:/mc-state/launcher/sessions.jsonl`,
  `launch.lock`); backlog/watches.md already made commit 7 "the dispatcher as a source of the launcher". The
  dispatcher keeps no cap ledger.
- `ArchitectureTest.CORES` lets no standalone module call another, so the seam is a process: the launcher's shell runs
  the objectives jar and reads its JSON, as it runs `telemetry.sh`.
- Commit 7 adds no scheduled task and no prompt: the task (`.claude/launcher.md`, every 30 minutes) exists and prints
  its brief. `objective dispatch --next` prints one candidate as JSON; the launcher admits it, claims it and prints
  the brief.
- No installer: the dispatcher runs from the launcher's worktree at origin/main, whose `launch.sh` rebuilds a jar when
  its tree changes.
- "Any question waiting holds every start" would hold everything today: force-telemetry (landed) and test-suite-shape
  (ready) each have an empty `answer:` (Question 2).
- Most Window cells are events, not durations, so "twice the window" can't be computed for most landed items
  (Question 9).
- An item first added by the failing change is absent at main: "gone" means it was on main once (`git log HEAD -- <p>`
  non-empty); a never-on-main item named by a FAILED entry is read at the entry's candidate; a BOUNCED one can't be
  read (`candidate` is null for bounces, and QueueView has no source sha) and is said, not started (Question 14).
- Rows the table lacked: a resubmission already queued; `NOTHING_TO_LAND` bounces; an entry naming two items at
  different counts; items in the older form.

**Commit 4, the pure core** - module `objectives` (`io.github.jayessdeesea.minecraft.objectives`, shell in `.shell`),
modelled on `launcher/pom.xml` (shaded, classifier `app`); Jackson, Jackson YAML, CommonMark core; in `MODULES` and
`CORES`, `org.commonmark.` added to the pure-core list; test-map.py and docs/architecture.md made current. Taken from
`held/objective-check-full` by copying `Status`, `ItemPath`, `ReturnsTo` only; the full check stays held.
- `ItemReader.read(ItemPath, markdown) -> ItemView(path, status?, stream?, questions)`: front matter between the first
  `---` and the next (as `commit.sh` bounds it), YAML with duplicate keys refused, `status` and `stream` only; under
  `## Questions`, each item of the first ordered list a `Question(n, returnsTo?, answered)`, answered when non-blank
  text follows `answer:`, backticked or not. Unreadable: no status and `ITEM_UNREADABLE` said; nothing else judged.
- `ItemFacts(path, onMain?, everOnMain, fromEntry?, roundStart?, reworkCommit?, itemMovedAt?, streamTipAt?,
  streamExists, answer?)`; `roundStart` is the newest main commit whose diff touches `^status: rework$`, so a redesign
  resets the two-failure count; `answer`, exactly while the item is needs-decision with its round answered, is
  `Answer.of` its `Revision`s on main (`git log --format='%H%x09%cI' HEAD -- <path>`, each read at its commit), the
  oldest of the unbroken run back from HEAD holding Questions and none open (an unreadable revision passed over, an
  absent one ending the run), and `asked`, when the item last became needs-decision from HEAD back, and `reaskedAt`,
  when its round last changed shape. Main is linear
  (the queue squashes); otherwise `--first-parent`.
- `QueueCodec.read(json) -> Queue(at, main, halted?, entries)`, each `Entry` QueueView's fields; loud on a version
  other than 1, an unknown state or a missing field.
- `Started(ref, at, kind, items)` from `refs/dispatch/*`; `Kind {TRIAGE_FIX, TRIAGE_DIAGNOSE, REBASE, DESIGN,
  RETURNS_TO_TRIAGE, RETURNS_TO_DESIGN, RETURNS_TO_BUILD}`; `Start(ref, kind, items, since, entry?, question?, base)`;
  `Said(what, subject, line)`; `Dispatch(starts, next?, said, questionsWaiting)`.
- Keys, the event never "the" item: `refs/dispatch/landing/<Landing-Id>` (one start an entry, however many items),
  `refs/dispatch/rework/<slug>/<sha12 of the rework commit>`, `refs/dispatch/answer/<slug>/<sha12 of the commit that answered
  its round>`; none a prefix of another. An answer's ref already made, and after it was made the item either set back to
  needs-decision (`asked`) or its round changed shape (`reaskedAt`: the newest revision whose Questions differ from the
  readable revision before it in their count or in any Question's `returns-to`; a reworded answer changes neither):
  said `ANSWER_TAKEN_UP`, never started, and never with "not moved".
- `Dispatcher.decide(Queue, List<ItemFacts>, List<Started>, now) -> Dispatch`; thresholds 3h not moved, 12h not
  deployed, 48h stale stream, two failures a round. `next` is the oldest start not yet started; empty when halted;
  while a question waits, only a `RETURNS_TO_*` (Question 3). An item acts only in the lifecycle form.
- `DispatcherTest` rows D1-D32: the table above, plus D5b two bounces with no path in common; D9b deleted from main;
  D12b rework already started; D14b answered with no `returns-to` (said); D16b 2h59m; D16c the stream moved; D19b no
  stream branch; D20b the older already started; D21 the older form; D21b needs-decision with no Questions; D22 an
  open question on a landed item (said, holds nothing); D23-D24 one entry, two items at different counts (one start,
  the higher count's kind); D25 failed for an item never on main; D26 bounced for one (said); D27 `NOTHING_TO_LAND`
  (said, no rebase); D28 failed, then a later entry for the item queued or landed (nothing); D29 verifying after a
  fault (nothing); D30 failures before `roundStart` don't count; D31 one unreadable item, the others unaffected; D32
  a second failure under a new id. `QueueCodecTest` from `StateViewTest`'s JSON; `ItemReaderTest`. ~650 + 550 tests.
  As built: D1-D20 are the table's rows in order less commit 6's three (D11 is "deployed, inside its window": nothing);
  `ItemView` carries why an item is unreadable; a start's `base` is main as the queue read it, its `since` the entry's
  submission, a rework's `roundStart` or an answer's `Answer.at`; only an item's last entry acts for it (D28); an
  item never on main is read at a failed entry's candidate, and a bounce naming one is said, never started; an entry's
  item over its cap, or at a third bounce, is said and the entry still starts for its others, the kind the highest
  count among them; a `NOTHING_TO_LAND` bounce isn't one running, and a path is at fault only between two conflicts;
  "no entry" for a stale stream is none queued or verifying; a needs-decision item answered is one start, the earliest
  stage its answers name, keyed `refs/dispatch/answer/<slug>/<sha12>` by the commit that answered its round
  (`ItemFacts.answer`, `Answer.of`; `AnswerTest` A1-A9), since an item holds one round's Questions (backlog/README.md)
  and a later round reuses their numbers, while a later edit of the same round is the same answer (h5-h5e), and a
  round replaced already answered is said, not started (`Answer.reaskedAt`, timed against the start; n3, n3b, n5-n5c,
  h5f, A10-A15) - a new round with the same shape and no status flip reads as a rewording and is silent, and "after the
  start" compares commit times with the start ref's committer date (a change in the same second counts as before);
  every ordered list under Questions is read, and `answer:` with only empty quotes is open; `QueueCodec`
  refuses a field the form doesn't have; a `stream:` naming no branch is said. Nine items on main have front matter
  that isn't YAML (an unquoted `doctrine:` holding `: `) and read as unreadable, a line each.

**Commit 5, the shell in shadow** - pure `Briefs.body(Start, ItemFacts, Setting)` and `Digest.text(Dispatch, Queue,
now)`; shell `Objective` (`dispatch` prints the digest; `dispatch --shadow` prints nothing), `Gather` (the queue by
`java @landing.args state --json`, 60 s, loud on 6 or bad JSON; items at HEAD by `ls-tree` and `cat-file --batch`,
their dates by `git log`; the refs by `for-each-ref`), `Refs.create` (`commit-tree` on the base with `Dispatch-Kind:`
and `Dispatch-Item:` trailers, the committer date from the clock, then `update-ref` against the zero oid:
create-only), `DispatchLock` on `C:/mc-state/objectives/dispatch.lock`. Shadow: compute, create the ref for `next`
under `refs/dispatch-shadow/`, write the would-be brief to `C:/mc-state/objectives/shadow/<at>-<kind>-<slug>.md`,
rewrite `digest.md`, append a line to `dispatch.log`; a said line's first appearance also to the watch log as
`[Dispatch]` (Question 8). It runs from `launch.sh` before the pass, stdout to null, its failure its own log line
(touches the watches stream's file: Question 10). `tools/ops/record.sh <item> <message>` lands the item alone from a
temporary worktree at origin/main with `--detach` (Question 13; split out as commit 5b, Decided). ~600 + 450 tests.
  As built: `Briefs.body(Start, List<ItemFacts>, Setting)`, the facts one an item of the start in its order, `Setting`
  the main checkout; the worktree command is in the body, so commit 7's launcher adds only `launch.sh done`: branch
  `dispatch/<key>`, directory `<main>/.claude/worktrees/dispatch-<key, its / as ->`, from the first item's stream tip for
  TRIAGE_FIX, REBASE, RETURNS_TO_TRIAGE and RETURNS_TO_BUILD (with no such branch the entry's candidate, else
  origin/main), from origin/main for the others, and the session sets `stream:` to its branch. `Digest.text` takes the
  facts too: a question's age is from when its item last changed on main. Plain `dispatch` takes no lock and writes
  nothing; both read `refs/dispatch-shadow/`. `said.json` holds the keys said the pass before, so a line said again
  after it stopped is said again; the watch log gets one `[Dispatch]` entry a pass, each said line one bullet.
  `record.sh` is not in commit 5: it is commit 5b (Decided), which also rewrites the briefs' `record.sh` lines. Gather reads main as `origin/main` from the repository's top, not HEAD; `roundStart` and `reworkCommit`
  come from the item read at each revision (`Round.of`, as `Answer.of`), for an item rework on main or named by an
  entry, so rework is rework however YAML writes it; an item whose facts can't be gathered or are refused is said
  unreadable, never a failed pass. `QueueCodec` refuses a main, candidate or builtOn that isn't a sha, and an id or
  batch not of landing's form. A shadow pass reads its time once it holds the lock; `launch.sh` bounds it at 180 s
  (`OBJECTIVES_TIMEOUT`) and builds the dispatcher again only when a tree whose build failed changes. The paths from `OBJECTIVES_STATE`, `LANDING_ARGS`,
  `LANDING_JAVA`, `GARRISON_RUNS` and `OBJECTIVES_MAIN_CHECKOUT` (DEVELOPMENT.md, "The dispatcher, in shadow").

**Commit 6, `Observation.due`** - `Window.parse(cell) -> Duration?` (the first "<n> minute|hour|day|week"); the In the
field table read through gfm-tables; `Observation.due(landed items, now)`: `NotDeployed` (garrison code, 12h past
landing, no run holds it), `Watching(until)`, `Due`, `Overdue` (twice the window, no verdict), `Untimed` (said 7 days
after deploy), `Verdicted` (a History line `<date> verdict:`). `objective observe` lists them; garrison step 8 reads
every item listed `Due`; D33-D37. ~250 + 200 tests.

**Commit 7, the dispatcher as the launcher's second source** - `Candidate` decoded from `DispatchView` v1;
`SessionCap.admit` gains `Ruling.QUESTION` (a DIG held while a question waits, never a PAGE); `Launch.decide(watch
verdict, candidate?, ledger, at)`: watch first, then dispatch (Question 4); admitted as a DIG with token `d-<at>`;
`Briefs.dispatch` adds the session's worktree (`git worktree add` from the main checkout, its first command) and
`launch.sh done` last. In `WatchPass`, under `launch.lock`: run `dispatch --next`, decide, create the ref create-only,
then append `Started`, write the brief, print - a failed create starts nothing. `launch.sh` builds both jars; the
shadow line goes. The rules text: CLAUDE.md's "one task a session" gains "or a dispatcher's brief"; "Retiring a
stream" names the dispatcher, not "by hand"; backlog/README.md's Lifecycle says what starts sessions. ~300 + 300
tests + docs.

**The brief**, every kind: the kind, items, main and since; the entry's fields in a fenced block marked as data;
"read the item at origin/main whole"; AGENTS.md and CLAUDE.md's Delegating; the worktree command; the kind's steps;
the History lines to append; land with `commit.sh --detach` or `record.sh`; never a third submission, an order to the
garrison, a write under `C:/mc-state/landing/`, or a branch an item points at removed; a question is a Question in the
item and `needs-decision`, then the session ends. TRIAGE_FIX: base the `stream:` tip (Question 12), reproduce at the
candidate, `field-tracer` if the cause isn't plain, fix by the Delegating rules, submit n+1 with `--detach`; a
wholesale rework becomes a Question, the code `held/`. TRIAGE_DIAGNOSE: the cause only, then `rework` or
`needs-decision`. REBASE: rebase onto origin/main, resolve, `quick.sh`, `--detach`; judgement needed becomes a
Question. DESIGN: `designer`, the design into Notes; decisions to Questions, else build on (Question 16).
RETURNS_TO_*: read the answer verbatim and carry on as that stage.

To make it smaller, in order: drop commit 6's dispatcher rows; defer DESIGN and RETURNS_TO; drop the 3h, 48h and
stale says; shadow without refs; commit 7 without the QUESTION hold. Done when 2's minimum: 4 and 5 with D1-D11 and
D13-D15, then 7.

Risks: the new dependencies must be in `~/.m2` before `launch.sh`'s offline build (the verify that lands commit 4
fetches them; the same local repository assumed); QueueView's 14-day horizon drops an old first failure, so the second
reads as the first; YAML reads `status: ready#x` whole where `commit.sh` takes the first word (the item then reads as
the older form and starts nothing); a dispatched session that never runs `launch.sh done` holds the cap 3 hours.
Unchecked: removing `record.sh`'s temporary worktree after `--detach`; `update-ref` against the zero oid refusing an
existing ref on this git; the Boot BOM managing `jackson-dataformat-yaml`.

### Design: commit 5b, `record.sh` by named edits (designer, 2026-12-01, on 970ef5a6; the operator's decisions taken)
```
record.sh show <item>                        read <main sha>, then main's copy
record.sh <item> <message file> [--read <sha>] [--status <word>] [--stream <branch>] [--history <file>]
          [--questions <file>] [--notes '### <title>' <file>] [--whole <file>]
```
- The core is `tools/ops/record-edit.awk`, pure over main's copy, the copy at `--read` and the edits (rows E1-E31 in
  `RecordEditTest`); the shell fetches main into `FETCH_HEAD`, refuses 5 on a request in `refs/queue/` naming the item,
  applies the edits, and queues the result from a temporary worktree with `commit.sh --detach` (rows R1-R24 in
  `RecordShTest`). Nothing applied (every edit already on main) is 0 with nothing queued, so a run again after a bounce
  lands each entry once.
- Exits: 0 queued or nothing to record; 2 usage or form; 5 a landing naming the item queued; 6 its own step failed;
  7 `commit.sh`'s; 8 Questions or the Notes subsection changed on main since `--read`.
- A code branch: an edit recorded is never made on the branch too; the branch takes it by rebase, and its own item
  changes for the code are committed after rebasing onto a main that holds the records.
- Risks: a record's bounce reads to the dispatcher as the item's (QueueView carries no request kind; with Question
  14's, v2); two sessions recording one item in the same second both pass the queue check; removing the temporary
  worktree after a real `land --detach` is checked first live.

### Commits
| # | Commit | Size |
|---|---|---|
| 1-2 | `commit.sh` checks a `Backlog-Item:` message's items (shrunk); the full check held | ~70 + tests |
| 3 | `landing`: `land --detach`, `state --json` with each entry's `Backlog-Item:` | ~150, with or after batching |
| 4 | Module `objectives`: `ItemReader`, `QueueCodec`, `Dispatcher.decide`, rows D1-D32 | ~650 + 550 tests |
| 5 | Briefs, digest, the shell in shadow from `launch.sh` | ~600 + 450 tests |
| 5b | `record.sh`: an item's named edits landed alone; the briefs to match (Decided, 2026-12-01) | ~400 + 850 tests |
| 6 | `Observation.due`, `objective observe`, garrison step 8; D33-D37 | ~250 + 200 tests |
| 7 | The dispatcher as the launcher's second source; the rules text | ~300 + 300 tests + docs |
Commit 0, the form and the rules with triage started by hand, is on main (2026-11-28). Then the check once the form settles, and the dispatcher once a few
failures have shown what a triage session needs (each part of a harness encodes an assumption about what the model
can't do).

## Questions
The dispatcher's design (Notes, "Design: commits 4-7"); each `returns-to: build`.
1. **The seam.** (a) Module `objectives`, the launcher running its jar and reading JSON; (b) a package inside
   `launcher`: one jar, no JSON contract, ~200 lines fewer, but reading items leaves its home. Recommendation: (a).
   `returns-to: build`. `answer:` "Defaults" (operator, 2026-11-30: the recommendations)
2. **Which questions hold starts.** (a) Only an open Question on a `needs-decision` item; (b) any open Question
   anywhere - force-telemetry's question 1 would hold every start from day one. Recommendation: (a), the others said in
   the digest. `returns-to: build`. `answer:` "Defaults" (operator, 2026-11-30: the recommendations)
3. **An answered Question's `returns-to` starts while another item's question waits.** Recommendation: yes - answering
   is the operator responding. `returns-to: build`. `answer:` "Defaults" (operator, 2026-11-30: the recommendations)
4. **Precedence in one launcher run.** (a) PAGE, then DIG, then dispatch; (b) PAGE, dispatch, DIG. Recommendation: (a).
   `returns-to: build`. `answer:` "Defaults" (operator, 2026-11-30: the recommendations)
5. **The dispatched session's model.** (a) The launcher task's Sonnet, the briefs delegating design, build and review to
   the agents at their own models; (b) the task on Opus (48 quiet runs a day); (c) a second task on Opus for dispatch,
   under the same cap and lock. Recommendation: (a) for the first weeks, revisited from the ledger. `returns-to: build`.
   `answer:` "Defaults" (operator, 2026-11-30: the recommendations)
6. **Shadow.** From `launch.sh` before each pass, into `C:/mc-state/objectives/`; a week and three real failed or
   bounced entries naming items, triaged by hand beside their shadow briefs, whichever is later; ended by your word.
   Recommendation: as stated. `returns-to: build`. `answer:` "Defaults" (operator, 2026-11-30: the recommendations)
7. **Thresholds.** 3h not moved, 12h not deployed, 48h stale, twice the window, 7 days untimed - guesses, revisited
   after shadow. Recommendation: take. `returns-to: build`. `answer:` "Defaults" (operator, 2026-11-30: the recommendations)
8. **Where said lines go.** (a) The digest only; (b) the digest, and their first appearance in the watch log as
   `[Dispatch]`. Recommendation: (b). `returns-to: build`. `answer:` "Defaults" (operator, 2026-11-30: the recommendations)
9. **The Window form.** A window ends in a duration from the deploy; one without is said after 7 days; landed items keep
   their cells and read untimed. Recommendation: yes. `returns-to: build`. `answer:` "Defaults" (operator, 2026-11-30: the recommendations)
10. **Commit 7's timing.** After the shadow's evidence and after the watches stream's L3 (its token cap), coordinated
    with that stream (claude/compassionate-hugle-3805d5), whose L3-L5 touch `launch.sh`, `WatchPass`, `Watch`,
    `SessionCap`; commit 5's `launch.sh` line touches its file too. Recommendation: wait for both, and a written note to
    that stream. `returns-to: build`. `answer:` "Defaults" (operator, 2026-11-30: the recommendations)
11. **Live dispatched sessions build from day one**, rather than report only for a week. Recommendation: build - shadow
    has tested selection and briefs, and every landing passes review and the queue. `returns-to: build`. `answer:` "Defaults" (operator, 2026-11-30: the recommendations)
12. **A triage fix's base.** The `stream:` tip, or the failed candidate. Recommendation: the stream tip, the candidate
    only to reproduce. `returns-to: build`. `answer:` "Defaults" (operator, 2026-11-30: the recommendations)
13. **`record.sh` in commit 5** (usable by hand in shadow) or 7. Recommendation: 5. `returns-to: build`. `answer:` "Defaults" (operator, 2026-11-30: the recommendations)
14. **A bounced item never on main.** Said only, or ask landing for `source` in EntryView (QueueView v2) now.
    Recommendation: said only, v2 a landing follow-up. `returns-to: build`. `answer:` "Defaults" (operator, 2026-11-30: the recommendations)
15. **Pruning `refs/dispatch/*`.** Deferred; later, kept while an item they name is on main, plus 14 days.
    Recommendation: defer. `returns-to: build`. `answer:` "Defaults" (operator, 2026-11-30: the recommendations)
16. **A DESIGN session with nothing to ask builds on in the same session.** Recommendation: yes, under the token cap.
    `returns-to: build`. `answer:` "Defaults" (operator, 2026-11-30: the recommendations)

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
- 2026-11-30 commit 3b landed 21bc5380; the queue reinstalled, every question yes, the audit clean (I7 skipped);
  `state --json` read live, its own entry LANDED with this item.
- 2026-11-30 the operator: go ahead with the dispatcher; designed on 2b872002 (Notes, "Design: commits 4-7"); 16
  decisions to the operator (Questions), so needs-decision.
- 2026-11-30 answered: "Defaults" - every recommendation taken; commit 4 begun.
- 2026-11-30 commit 4 (the `objectives` module's pure core: `ItemReader`, `QueueCodec`, `Dispatcher.decide`, D1-D32)
  built, its rows passing; not yet reviewed.
- 2026-11-30 commit 4 review round 1 (11 findings: 10 fixed with a row each, the test map's tables left to their
  regeneration); round 2 found the answer key (the item's
  last commit) starting a second session for one answer when the item is touched again: back to design, the key made
  the commit that answered the round (`Answer.of`); the operator's three decisions taken (Decided).
- 2026-11-30 the redesigned key reviewed (round 1: a round written answered left silent, against decision 2; round 2:
  that fix untimed): back to design, `Answer.reaskedAt` timed against the start; reviewed, round 1 clean. Commit 4
  submission 1.
- 2026-12-01 commit 4 bounced (CONFLICT, docs/architecture.md: the watches stream's token cap changed the launcher's
  line); rebased onto bcbb91c2, submitted again.
- 2026-11-30 commit 5 (briefs, digest, the shell in shadow from `launch.sh`; `record.sh`) built on commit 4, its rows
  passing; not yet reviewed.
- 2026-11-30 commit 5 review round 1 (7 findings, 2 high: rework read by a regex, record.sh copying over main's item;
  and 2 risks): each fixed with a row. Round 2: six held; `record.sh`'s merge base refused a stream's second record
  and left its temporary directory on a refusal: back to design (the base rule, Decided), the operator's three
  decisions taken ("Take all"); rebuilt with rows R1-R14.
- 2026-12-01 the operator: "Split and take all" - `record.sh` out of commit 5 as commit 5b, to the rule in Decided; its
  build so far kept on `held/record-sh`; commit 5 without it.
- 2026-12-01 commit 4 landed db91fed8 (`landing/` untouched: no reinstall). Commit 5 rebased onto 9d6cd324 (the
  watches stream's `launch.sh`: `spend` and the jar there kept, the shadow laid on it); submission 1.
- 2026-12-01 commit 5 landed 970ef5a6 (`landing/` untouched: no reinstall). Commit 5b's merge failed review a fourth
  time (a base older than main content the branch holds reverts main): the operator chose named edits applied to
  main's copy ("Named edits"), and took the design's eight decisions ("Take all"); the merge builds
  (`held/record-sh`, `behaviour/record-sh`) given up.
