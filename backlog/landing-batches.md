---
status: needs-decision
priority: P1
depends-on: [landing-queue]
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
- The queued entries, up to the largest batch, land on one verify of the whole suite.
- A red batch fails only its culprit; the rest land with the next batch, uncharged.
- `landing audit` clean, with I2 as rewritten below and the new I9.

## Notes

### Decided (operator, 2026-11-28)
- Batch the queued entries. A batch's tip is verified with the whole suite; the commits below it are not verified alone.
- Main stays linear, one commit an entry with its own `Landing-Id`, so `git bisect` and a revert of one entry still
  work; only the queue pushes, and only main is pushed.
- On red, find the culprit rather than fail the batch; innocent members are not charged; entries queued meanwhile join
  the next batch.
- No integration branch that anyone merges into: the candidate stack is a ref the queue owns, reset every batch.
- A failed build ends with a session that triages it, from what the queue records (backlog/objective-lifecycle.md).

### The operator's decisions still open (the design's recommendation first)
1. The largest batch: 8 (`batch.max`, 1 the off switch); or 4; or all that is queued. At about 6% red an entry a batch
   is red 22% of the time at 4, 39% at 8, 63% at 16.
2. After a culprit is ejected: the rest join the next batch with the whole suite; or only the failing tests on the
   rest, then land (unsound when Maven skipped modules below a failure); or bisect with whole verifies.
3. A failing test that passes on rerun: record a flake and re-form the batch, an entry in two flake batches running
   going alone; or land and record it (main's tip is then not always a whole-suite pass); or rerun the tip whole. Detecting no flake is not open: it charges the last member for a flake at the tip.
4. No verdict in a batch of more than one (a stall, the cap, a crash): no one charged, its members go next alone; or
   halve the batch until it pins one (fewer verifies at 8: the session that wrote this up recommends halving); or
   retry it.
5. A member that conflicts with one ahead of it, not with main: held for the next batch; or bounced at once.
6. A waiter's exits: no new code - the culprit gets 1, innocents and held entries keep waiting; or a new exit.
7. Targeted runs: `verify.sh` takes scopes (whole, build, named tests); an entry that changes the gate (`verify.sh`, a
   `pom.xml`, `junit-platform.properties`) goes alone.
8. Caps for targeted runs: the same stall limit and floor as a whole verify until measured; or their own cap now.
9. Exempt entries (docs-only, landed without the suite): a leading run of them lands first as its own batch; or they
   jump the queue.
10. Main moved under a batch's push: no member charged, three running halt the queue; or as today against each.
11. Order: thread dumps, then the reinstall that never waits (backlog/landing-queue.md, Left 1 and 2), then this
    design's commit 5 on; commits 1-4 any time. The reinstall comes first because the first `Batch` line is exit 6 to
    every `land` waiting on the old jar; without it, commit 5 installs only on an empty queue with no waiter.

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

Value types, all pure in `landing`: `BatchId` (EntryId's form, a distinct type); `Batch(BatchId, Sha base,
List<Member>)` and `Member(EntryId, Sha candidate, Sha parent, Optional<String> exempt)`; `Scope` = `Whole`,
`Tests(classes)`, `Build`; `ProbeOutcome` = `Passed`, `Red(failing classes, skipped modules, errors)`,
`Ended(FaultKind)`, `NoOutcome`; `BatchLog`, one batch folded from the journal; `Policy(max, confirm, ...)`, the
operator's decisions as a value from `Config`.

State and owners are unchanged in kind. The journal (the lock holder writes it, kept whole) holds everything that must
survive a restart, so a culprit search resumes from it across runs. Landed is still a trailer on main. Witness files:
`verify-progress.json` gains the batch and members; `verify-history.json` takes whole-suite passes only; each probe's
log is kept under `probes/<batch>/`, the last ten batches.

New journal lines; a new jar reads every old line, an old `Attempt` with no batch folding as a batch of one:

| Record | Meaning |
|---|---|
| `Batch` (base, members in order) | the stack formed, written after every candidate is built |
| `Attempt` + optional `batch` | one a member: its candidate on its parent in the stack |
| `Probe` / `Probed` (candidate, scope, tests; passed, failing, skipped) | a verify begun, and its answer |
| `Fault` + optional `batch` | a batch of more than one carries `batch` and no entry |
| `Verified` + optional `batch` | members 1..k, oldest first, just before the push |
| `Held` | not stacked this time; settles nothing, no try |
| `Flake` | the same commit failed whole and passed on its failing tests |

No "batch ended" record: the fold says when a batch is over, from main.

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
written. `Stale.check` is given `base..stackTip` where it is given `base..mainTip` today.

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

#### Commits, each landing through the queue and taking effect at a reinstall
| # | Commit | Size | Risk |
|---|---|---|---|
| 1 | Room: `shell/Candidates` and `shell/Pusher` out of `IntegratorRun`, no change of behaviour | ~250 moved | low |
| 2 | The reader first: `BatchId`, the new records and fields, the `Batches` fold, the `tries` rule; nothing writes them | ~350 + tests | the codec's field order is for good; installed, it makes a later rollback to it safe |
| 3 | The pure decisions with the rows above, not wired | ~500 + ~600 tests | low |
| 4 | `verify.sh` scopes; `Verifier.run` takes an environment | ~80 | `-Dtest` across the reactor, proven by hand |
| 5 | The shell wired at `batch.max=1` with the confirm off, which is what keeps outcomes as today; journal lines new; `mayPush`, `Waiting`, `VerifyProgress`, I2 and I9 | ~600 | the risky one: crash points; top-model review, one live landing as canary |
| 6 | Batches of more than one: held, bisect, charge, no verdict going alone; docs | ~200 + ~500 scenario tests | |
| 7 | The flake confirm and its record | ~150 | |
| 8 | Triage: `landing state`, `refs/landing/failed`, audit notes, pruning | ~200 | |

#### Unsure
- Whether surefire's `-Dtest` takes the fully qualified names `MavenLog` records, across a reactor: not run.
- How long a build-scope or small tests-scope probe takes from clean classes: unmeasured.
- A failed entry landed again unchanged costs its batch a bisect each time; a guard needs its `Landing-Source` in the
  journal. Not designed.
- Whether git's gc can prune a candidate mid-batch: `refs/landing/batch/<id>` holds the tip, and so every candidate
  below it.
- How much of `QueueTest`, `CrashTest`, `Amendment2Test` and `ReviewRowsTest` asserts journal shapes commit 5 changes.
