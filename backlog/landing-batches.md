---
status: in-progress
priority: P1
depends-on: [landing-queue]
stream: claude/suspicious-poincare-18081a
---

# The landing queue verifies what is queued as one batch, and finds the one that broke it

## Why
The queue verifies one entry at a time, so changes land at most one a verify's length - 38 to 59 minutes, about 50 -
however many streams are open (docs/development-lifecycle.md, "The verify is the bottleneck"). On 2026-11-28 five
entries stood queued, about four hours to clear. The operator (2026-11-28): "if an earlier stage goes through multiple
versions of a build, the next stage only accepts the most recent one. This means we do not fully test each version of
software, which is normally fine", then "Batching is going to be the fix." That reverses the 2026-11-26 decision of
"no batching" (backlog/landing-queue.md).

## Done when
1. The queued entries, up to the largest batch, land on one verify of the whole suite.
2. A red batch fails only its culprit; the rest land with the next batch, uncharged.
3. `landing audit` clean, with I2 as rewritten below and the new I9.

## Notes

### Decided (operator, 2026-11-28)
- Batch the queued entries. A batch's tip is verified with the whole suite; the commits below it are not verified alone.
- Main stays linear, one commit an entry with its own `Landing-Id`, so `git bisect` and a revert of one entry still
  work; only the queue pushes, and only main is pushed.
- On red, find the culprit rather than fail the batch; innocent members are not charged; entries queued meanwhile join
  the next batch.
- No integration branch that anyone merges into: the candidate stack is a ref the queue owns, reset every batch.
- A failed build ends with a session that triages it, from what the queue records (backlog/objective-lifecycle.md).

### The design's recommendations, taken as written (operator, 2026-11-28)
1. The largest batch is 8, `batch.max` in the config; 1 turns batching off. At about 6% red an entry, a batch of 8 is
   red about 39% of the time.
2. After a culprit is ejected, the rest join the next batch with the whole suite.
3. A failing test that passes on rerun is recorded as a flake and the batch re-forms with what queued meanwhile; an
   entry in two flake batches running goes alone, where red is final. Detecting no flake is not open: it charges the
   last member for a flake at the tip.
4. A batch of more than one with no verdict (a stall, the cap, a crash) charges no one; its members go next alone,
   where today's two strikes and five tries apply. (The session that wrote this up recommended halving the batch
   instead; the design's recommendation was taken.)
5. A member that conflicts only with one ahead of it is held for the next batch.
6. No new exit: the culprit's waiter gets 1; innocent and held members keep waiting.
7. `verify.sh` takes scopes (whole, build, named tests); an entry that changes the gate (`verify.sh`, a `pom.xml`,
   `junit-platform.properties`) goes alone.
8. Targeted runs keep the whole verify's stall limit and floor until measured.
9. A leading run of exempt entries lands first as its own batch, with no verify.
10. Main moved under a batch's push charges no member; three running halt the queue.
11. Order: thread dumps and the reinstall that never waits (backlog/landing-queue.md, on main), then commit 5 on. A `land`
    waiting on a jar from before `landing.args` answers 6 at the first `Batch` line, and one on a later jar 5; so
    commit 5 installs only after an install has printed "pruned ...landing.jar", which is the second install after the
    cutover, once `$STATE/task.xml` exists (backlog/landing-queue.md, In the field).

### Two more rules, from a file that bounced four entries (2026-11-28)
`docs/test-map.md`'s generated regions (totals, per-tier counts) are rewritten by every change that reruns
`tools/ops/test-map.py`, so any two changes in flight conflict there with nothing real between them: telemetry and the
exemption bounced on it twice each, after waits of an hour and a half to three hours for their turn.
- **A stream never commits a region derived from the tree.** The integrator regenerates each one on each member's
  candidate, in stack order and before `Batch` is written (the candidates' shas are in `Batch`, the `Attempt`s and
  `MayPush`'s chain), so the verified commit holds the derived text and no two entries can conflict on it. The
  generator is the candidate tree's own, so a change to it is judged by itself, run under the verifier's cap; one
  that fails is the entry's bounce, a reason of its own, not an integrator fault. `verify.sh` runs each generator's
  `--check`, so the result is checked by the gate, not by the integrator alone. The derived regions are named in one
  place, with their generators. This is the rule that removes those four bounces.
- **An entry is checked against main whenever main moves**, not only at its turn: `git merge-tree --write-tree` per
  queued entry, seconds each, and one that conflicts is bounced then. Under batching, Form already places every entry
  up to `batch.max` against main, so this adds a check only for entries past it; on 2026-11-28 it would have bounced
  the first pair 45 minutes sooner and the second pair no sooner.

### Outside this change
A targeted rerun costs about 5 minutes early in the reactor and about 45 in `app`, set by one class; what the verify's
time is made of is backlog/verify-time.md's.

The exemption (docs-only entries landed without the suite) is on main (5a0a6a39); decision 9, the "every member
exempt" row, `Verified`'s `exempt` and I2's exempt clause build on it.

### Design (designer, 2026-11-28, on fed8c078 - the exemption - as if landed)

#### The unit and its state
A batch is a named stack: candidates `c1..cn` on base `c0` (main's tip when formed), `ck` member k on `c(k-1)`, each
with its own message, author and `Landing-Id`. A single entry is a batch of one: one code path.

Value types, all pure in `landing` and on main, their javadoc their home: `BatchId`, `Member`, `Scope`, `BatchLog`,
`Batches`, the records below, `ProbeOutcome`, and `Policy(max, confirm)`, the operator's decisions as a value from
`Config`.

State and owners are unchanged in kind. The journal (the lock holder writes it, kept whole) holds everything that must
survive a restart, so a culprit search resumes from it across runs. Landed is still a trailer on main. Witness files:
`verify-progress.json` gains the batch and members; `verify-history.json` takes whole-suite passes only; each probe's
log is kept under `probes/<batch>/`, the last ten batches.

New journal lines; a new jar reads every old line, an old `Attempt` with no batch folding as a batch of one:

| Record | Meaning |
|---|---|
| `Batch` (base, members in order, why a batch of one goes alone) | the stack formed, written after every candidate is built |
| `Attempt` + optional `batch` | one a member: its candidate on its parent in the stack |
| `Probe` / `Probed` (candidate, scope, tests; passed, failing, skipped, errors) | a verify begun, and its answer |
| `Fault` + optional `batch` | a batch of more than one carries `batch` and no entry |
| `Verified` + optional `batch` | every member, oldest first, just before the push: a batch lands whole |
| `Held` | not stacked this time; settles nothing, no try |
| `Flake` | the same commit failed whole and passed on its failing tests |

No "batch ended" record: the fold says when a batch is over, from main.

What commit 5 on must honour of the reader (review, 2026-11-28):
- Every `Fault` written from a batch's header to its end names the batch, the catch-all paths in `IntegratorRun`
  included; an unbatched fault about a member is in no `BatchLog`, so the fold reads its probe as a crash while
  `Entries.tries` takes the try back.
- A batch's `Fault` with no entry is unseen by `Waiting.newestFault`, `landing state`'s fault list and `Streak` (whose
  `OUTSIDE_PUSH` is entry blame): decision 10's "three running halt the queue" needs a reader by commit 6.
- `Entries.state`'s `Verifying(attempts)` still counts batched `Attempt`s, shown as the waiter's "attempt N".

What commit 5 on must honour of the decisions, where they settle what the design left open:
- `Forming.pick` is given the `alone` map; deriving it (an earlier no-verdict probe, two flake batches running, a change
  to the gate) is the wiring's.
- `Stacking.place` is given the entry's own paths and the members ahead with theirs. A stack conflict no member ahead
  could have made is `Faulted(MERGE_TREE)`, so the paths must count a rename as both names: a scenario row for a
  rename/modify conflict.
- `Culprit.next` writes nothing for no verdict: a crash mid-probe, a red tip that builds, a watchdog end are
  `Over(ALONE)` for more than one member and `Over(AGAIN)` for one, today's strikes and tries. Whether the shell
  journals a fault for them is commit 5's. A batch of one red with no failing class is charged at once. A refused
  push with main unmoved is `Land` again, with no new verify. On a batch of one folded from a pre-batch `Attempt`, a
  `Verified` or `Fault` not after a `Probe` is not an answer: it probes again.
- A misused `VERIFY_SCOPE` exits 2 with its line on stderr and in `$VERIFY_LOG`; `VerifyOutcome` reads it as
  `VERIFY_NO_RESULT` and the fault's detail does not carry the line, so the fault should. A `tests` scope naming only
  classes that don't exist builds green with no test run: the caller must not read that as a verdict.
- `MayPush.allows` is yes only when the journal's last records are the `Verified`s of every member of one batch, in
  order, chained from its base, pushing the tip on that base; records before them are not read, so a re-land after a
  crash passes.

Nothing is "the current batch": `Batches.of(journal)` returns every `BatchLog` and the open one is passed as an
argument. `Integrator.next`, `Step`, `Entries.tries`, `IntegratorRun`'s attempt-verify-push, `Landing.mayPush`,
`Audit.landedVerified`, `VerifyProgress` and `Waiting` move from one entry to a batch; the waiter's estimate counts batches ahead, not entries. On `Verified`,
`batch` comes after `exempt`: the codec's field order is for good.

#### Pure decisions, with their rows
`Forming.pick(queued, alone, max)`: none queued, Idle; up to `max`, oldest first; an entry that must go alone (it was
in a probe with no verdict, in two flake batches running, or changes the gate) goes alone, and one further down the
queue ends the walk - `[a, b(alone), c]` is `[a]`, then `[b]`, then `[c...]`; a leading run of exempt entries is its
own batch, landed with no verify.

`Stacking.place(againstMain, againstStack)`: what is the entry's own against main bounces as today (conflict, nothing
to land, carries a landed change, malformed); what arises only against members ahead holds it for the next batch, `Held` naming the files and the members ahead
whose paths meet them. A fault on either merge is an integrator fault about the entry and ends forming with no `Batch`
written. `Stale.check` reads only what is landed, `base..mainTip`: an entry built on a member ahead is not stale, and
stacks on it with its own diff.

`Culprit.next(batch, landed, mainTip, policy)`:

| Batch so far | Answer |
|---|---|
| no probe | probe the tip, whole |
| every member exempt | land, no probe |
| tip whole passed | land all |
| tip red, failing {A} | probe the tip on {A}: the confirm |
| confirm passed | a flake: over, members rejoin (decision 3) |
| confirm red | bisect on {A}: the first failing prefix is the culprit, charged |
| red with no failing class (compile) | bisect on a build |
| a batch of one whose member must go alone, red | charged at once, as today; a lone member not marked alone gets the confirm like any other |
| a mid-bisect probe red on other tests than {A} | red is red: the culprit is at or below it |
| a build probe passes on a tip red with no failing class | no verdict: members alone |
| a `Probe` with nothing after it, in a later run | the crash reading, as an `Attempt` with nothing after it is today |
| n > 1 and the watchdog ended a probe, or a run died mid-probe | a fault with the batch; no one charged; members alone (decision 4) |
| an integrator fault on a probe | back-off, the same probe, halt at three, as today |
| main moved, no member on it | over, re-form |
| withdrawal of a member mid-search | over; withdrawn settled; the rest re-form |
| the culprit exempt | charged, and a `[Fault]`: the exemption's list is wrong |

`MayPush.allows(journal, sha, remoteSha)`: yes for the trailing run of one batch's `Verified`s, `c1` on base to `ck` on
`c(k-1)`, pushing `ck` on base; no for any prefix, any broken chain, or any other record last. The hook script is
untouched.

`MavenLog` gains the failing classes and the reactor-skipped modules of a red log.

#### The shell
One thread, one lock, one landing worktree, as now. Form: today's steps against main, then against the stack tip,
through `Stacking.place`; then `Batch`, the `Attempt`s, and `refs/landing/batch/<batch>` set to the tip. Probe: the
cap as today, `Probe`, the candidate checked out, `Verifier.run` with `VERIFY_SCOPE` and `VERIFY_TESTS`, `Probed` or a
fault. Land: `Verified` for members 1..k, push `ck`, fetch, delete the landed members' refs. Charge: `Failed`,
`refs/landing/failed/<id>` set to the culprit's candidate, its queue ref deleted. `verify.sh` reads `VERIFY_SCOPE`
(any other value exits 2; unset or `whole` as today, `build` with `-DskipTests`, `tests` with `-Dtest=` and
`-Dsurefire.failIfNoSpecifiedTests=false`); a tree whose `verify.sh` predates it runs the whole suite.

#### Journal and audit
- I2: every commit in `K..main` has one `Landing-Id` and its `Verified` (or `Adopted`); the last commit of each
  batch's run on main has a whole-suite `Probed` pass, or every landed member of that batch is exempt.
- I4 keeps its words, which now also keep a settled id out of any later batch.
- I9 (new): a batch's records are its own and batches never interleave - every `Attempt` naming B is of a member B's
  header lists, in order, each on the one before; every `Probe` names one of B's candidates; no record names B after
  a later `Batch`; `refs/landing/batch/*` is at most the last batch's.
- Tries: an `Attempt` in a batch of more than one is no try. A batch of one keeps its entry on its `Fault`, so today's
  strikes and five tries still fold.
- Kept, unnumbered: main's tip is always a whole-suite pass, or exempt commits above one.

#### Refs
| Ref | Writer | Life |
|---|---|---|
| `refs/heads/main` | the integrator's push only | linear, one commit an entry |
| `refs/queue/<id>`, `refs/queue-withdraw/<id>` | as today | as today |
| `refs/landing/batch/<batch>` (local) | the integrator | set at forming, gone when the next forms |
| `refs/landing/failed/<entry>` (local) | the integrator | the culprit's candidate, to reproduce it; kept while an item it names is on main (backlog/objective-lifecycle.md), else 14 days |
| stream branches | each stream | rebase only, as today |

Stage pointers past main (the garrison's canary, accepted) would be further refs that only fast-forward along main, a
red stage bisecting `pointer..tip` by `Landing-Id`. Not designed here.

#### What a failure hands over
`landing state <id>` prints a batch's members and what became of each, its probes in order with their logs, and the
line that reproduces the culprit (`git checkout <candidate>` and the Maven command for the failing classes). The
culprit's waiting `land` exits 1 and names it; for a waiter gone, a flake or a batch with no verdict, `landing audit`
notes each of the last 24 hours, which the garrison watch reads each pass.

#### What commit 6 on must honour of the wiring (commit 5, review 2026-11-29)
Every entry now goes the batch path as a batch of one, at `batch.max=1` (`Config` refuses any other value) and the
confirm off; the shell is `IntegratorRun`, its crash points `Steps` 11-13.
- An open batch is formed again on the next pass, not resumed through `Culprit.next`: resuming would write no new
  `Attempt` for a probe again, a land again or a refused push, and tries and the waiter's "attempt N" would fall below
  today's. Within a pass `Culprit.next` drives it. Commit 6 needs real resume for batches of more than one, and must
  replace the rule that an entry already attempted is formed first and alone.
- `Gather.forming` computes each queued entry's paths only above `batch.max=1`, so at 1 the `Batch` header's `alone`
  is empty; commit 6 derives it there.
- A batch of one's `Failed.detail` is today's text (the red `Probed`'s error lines); a batch of more than one takes
  `Culprit`'s wording.
- `verify-progress.json` keeps `"id"` (the batch's last member) beside `batch` and `members`, so a jar from before
  reads it; the reader takes a file with `"id"` alone as a batch of one.
- `Culprit.next` throws on a probe the current policy would not ask, so turning the confirm on (commit 7) must not
  read older batches through it.
- A batch's `Fault` with no entry still has no reader (decision 10, above).
- Probe logs under `probes/<batch>` are not kept yet (commit 8).

#### What commit 7 on must honour of batches (commit 6, review 2026-11-29)
Batches of up to `batch.max` (1 to 8, default 8; the live config names none, so 8 from the install) form, hold, bisect
and charge, the confirm off. A batch of more than one open with a `Probe` resumes through `Culprit.next`; one with no
`Probe` sends its members next alone (`Forming.alone`, "in a batch left with no probe"), so a crash before the first
probe is bounded by tries - an all-exempt batch whose push is refused also goes alone, each still with no verify.
- With the confirm off a red tip goes straight to the bisect, and a flake in any bisect probe charges an innocent ("red
  is red"); commit 7's confirm is at the tip only.
- `NO_VERDICT` is a new `FaultKind`: a jar from before commit 6 cannot read a journal holding one, so installing an
  older jar stops the queue until the journal is edited (DEVELOPMENT.md says so; nothing refuses it).
- An entry built on a member ahead holds that member's commits in its own candidate: if the member is charged, its change
  lands under the later entry's id, as at a batch of one.
- A withdrawal is read before each probe after the first, before `Charge` and before `Land`; one asked between that
  check and the push still lands.
- A batch's no-entry `OUTSIDE_PUSH` counts toward the halt of three with the integrator's own faults, and starts no
  back-off; `Waiting` reads a batch's faults with no strikes, and a later `Probe` of the batch supersedes one.

#### What commit 8 must honour of the confirm (commit 7, review 2026-11-29)
`batch.confirm` (default true; false is commit 6 exactly) reruns a red tip's failing classes on the tip; a pass is a
`Flake`, no one charged and no try, the members re-formed with the queue; a batch of one not marked alone is confirmed
too. A switch of the setting with a batch open re-plans the one step after the whole red under the other setting, with
no journal field: a bisect never probes the tip, so the reading is unambiguous.
- A `land` waiting on a jar from before the confirm, its entry still queued, exits 6 when a `Flake` or a confirm in a
  batch of more than one is written; its entry stays queued (DEVELOPMENT.md).
- The confirm's cap, like a bisect probe's, is the whole verify's, not what is left of `run.budget`: a whole verify and
  its confirm past the task's limit is killed mid-confirm and formed again as a try.
- The alone mark is lost when an alone batch ends with no outcome (a crash or an integrator fault): two more flakes
  are needed to mark it again. Tries and the halt at three bound it; commit 6's no-verdict mark is the same.
- An entry that changes the gate always goes alone, so it is never confirmed, at `batch.max=1` too.
- Flakes are not yet surfaced: `landing audit`'s notes of the last 24 hours (a flake, a batch with no verdict, a gone
  waiter) are commit 8's.

#### Commits, each landing through the queue and taking effect at a reinstall
| # | Commit | Size | Risk |
|---|---|---|---|
| 8 | Triage: `landing state`, `refs/landing/failed`, audit notes, pruning | ~200 | |

#### Unsure
- How long a tests-scope probe takes on a class late in `app`: a build-scope probe from clean classes took ~25 s of
  Maven time and a two-class tests-scope probe (one in `bot`, one in `app`) ~30 s, by hand on 2026-11-28.
- A failed entry landed again unchanged costs its batch a bisect each time; a guard needs its `Landing-Source` in the
  journal. Not designed.
- Whether git's gc can prune a candidate mid-batch: `refs/landing/batch/<id>` holds the tip, and so every candidate
  below it.
- How much of `QueueTest`, `CrashTest`, `Amendment2Test` and `ReviewRowsTest` asserts journal shapes commit 5 changes.

## Proven
1. `BatchesOfMoreTest` and `MoreThanOneTest`; at a batch of one `BatchOfOneTest`, `BatchFormingTest` and `CrashTest`; the
   decisions' `FormingTest`, `StackingTest`, `CulpritTest` and `MayPushTest`.
2. `BatchesOfMoreTest`'s bisect, charge and no-verdict rows, `CulpritTest`'s.
3. I2 and I9: `BatchAuditTest`.

## In the field
| What | Where | Seen when | By | Seen |
|---|---|---|---|---|
| A landing through the wired shell (the canary): `Batch`, `Attempt`, `Probe`, `Probed`, `Verified` with its batch in the journal, the entry on main, exit 0 | `journal.jsonl`, the waiter's exit | the first landing after the install that follows commit 5 | the next landing after the reinstall | - |
| `landing audit` clean with I2 and I9 | `landing audit` | after that landing | the same | - |
| A batch of more than one landing on one whole-suite verify | `journal.jsonl`: a `Batch` of k members, one `Probe` whole, k `Verified` | two or more queued at a turn, after the install following commit 6 | any landings | - |
| A flake confirmed and not charged: a red whole `Probed`, a tests-scope `Probe` on its classes passing, a `Flake`, the members re-formed | `journal.jsonl` | the first flaky red after the install following commit 7 | any landings | - |
| A red batch charging only its culprit, the rest landing next uncharged | `journal.jsonl`: bisect `Probe`s, one `Failed`, the rest's `Verified` in the next batch | the first red batch | any landings | - |

## History
- 2026-11-28 taken up by claude/suspicious-poincare-18081a for commits 1-4.
- 2026-11-29 commit 1 (Candidates and Pusher out of IntegratorRun) submission 1, landed 4621f612.
- 2026-11-29 commit 2 (the reader) submission 1, landed a657a0f9.
- 2026-11-29 commit 3 (the pure decisions) submission 1, from 5fdabe82.
- 2026-11-29 commit 3 landed eedd83c6.
- 2026-11-29 commit 4 (`verify.sh` scopes, `Verifier.run` takes an environment) submission 1.
- 2026-11-29 commit 4 landed df16eadc; the install after it printed "pruned landing.jar" (decision 11 met).
- 2026-11-29 commit 5 (the shell wired at `batch.max=1`) taken up, the operator's "Start commit 5".
- 2026-11-29 commit 5 submission 1, reviewed twice (round 1: 2 confirmed, 1 plausible, fixed; round 2 held).
- 2026-11-29 commit 5 landed 48e1bfc6; installed as landing-48e1bfc6.jar, audit clean. This line lands exempt, the first entry through the wired shell.
- 2026-11-29 commit 6 (batches of more than one) taken up, the operator's "Start commit 6"; no whole-suite landing through commit 5's path yet, so Probe/Probed is unseen live.
- 2026-11-29 commit 6 submission 1, reviewed twice (round 1: 3 confirmed, 3 plausible, 5 fixed; round 2 held).
- 2026-11-29 commit 6 submission 1 failed (BUILD_FAILED, charged as today): `ShellPartsTest.aVerifyWritingForeverIsCapped`
  could not delete its temp dir - the test's `ProcessTree` read the tree before the kill, and the looping root started a
  child after the read that outlived it. A flake from 2faf01f6, not commit 6's; the fix reads, ends and reads again until a
  read finds nothing alive and one read more adds nothing, as `Job.kill` does (reviewed twice; the remedy of round 2's
  one window applied on the operator's word, with no third round). The live check of commit 5's path: `Probe` whole and `Probed` (failing the class,
  `app` skipped) written as designed.
- 2026-11-29 commit 6 submission 2, with the `ProcessTree` fix.
- 2026-11-29 commit 6 landed a439a057 on its whole-suite `Probe` and `Probed` pass - the live check of commit 5's path,
  both halves now seen (the red half at submission 1). Installed as landing-a439a057.jar, `batch.max` unset so 8, audit
  clean.
- 2026-11-29 commit 7 (the flake confirm) taken up, the operator's "Start commit 7 when 6 lands".
- 2026-11-29 commit 7 submission 1, reviewed twice (round 1: code held, 1 confirmed install-path fault and 2 doc faults fixed in docs; round 2 held).
