---
status: proposed
priority: P3
---

# What the landing queue leaves open

## Why
The queue is built (docs/conventions.md, "Landing a change"). Only this machine pushes to main (operator, 2026-11-27),
so the hook is the whole of the refusal - a `--no-verify` push gets past it and only the audit names it, after the
fact; GitHub's own rules are long-term work. Throughput is backlog/landing-batches.md's. What is below is unsure, each
waiting on a live symptom or a measurement.

## Notes
- The journal is kept whole; compaction is later work (operator; the audit asks for it past 100,000 records).

## Unsure
- A writer who runs plain `git rebase origin/main` on a branch whose landed change was since reverted re-adds it; only
  review of the squash diff catches that.
- Whether `deploy.sh`'s `mvn install` into the shared `~/.m2` during a verify can change what the verify resolves.
- Whether the stall limit (15m) and the cap's floor (90m) fit a verify at normal priority: each verify's `longest quiet`
  and its time against expected, on `landing-task.log`, say whether either should move.
- Whether replacing `verify-progress.json` can fail on Windows while a waiter has it open: a waiter that cannot read it
  takes it as no verify running for that look; a write that fails is said once.
- Whether exempt entries alone should pass the budget gate: `IntegratorRun` asks `Integrator.cap` before it forms any
  batch, so with less than the cap's floor left in the run a docs-only entry waits for the next start, though it needs
  no verify. The operator's to say; not yet seen to hold one up.
- Nothing bounds `run.budget.minutes` to a day, while a pass is kept only up to 24h: past that, a passing verify would
  join no history, unsaid. Unreachable at the default 180m.
- An absent read of main's ref (rev-parse exit 1, likely git on Windows deleting then renaming a ref another process
  holds open) is read again, through `Gather.mainTip` alone; whether git can instead answer 128 mid-rename, which still
  fails at once, only a live symptom's text will say. `MainRefReadsTest` guards the one home by spelling, not by
  meaning, and `tools/ops/deploy.sh`'s bare `git rev-parse origin/main` is outside it.
- `job-check` gives a false NO when `JAVA_TOOL_OPTIONS` or `_JAVA_OPTIONS` is set (neither is, here).
- `commit.sh` says the commit count only when the landing exits 0 to its own waiter: one that ends 5 (more in the
  worktree, or still queued at `--timeout`), one whose session died while it waited, or one found landed by a later
  `commit.sh` that answers 2 does not say a profile or refactor pass fell due on it - `git rev-list --count
  origin/main` does. Gone when the passes come off the commit count (watches.md).
- The slowest tests `commit.sh` prints after a landing are read from the landing worktree's reports: with another
  entry queued, they may be that entry's verify, or one part-way through, not this landing's.
- How long a tests-scope probe takes on a class late in `app`: a build-scope probe from clean classes took ~25 s of
  Maven time and a two-class tests-scope probe (one in `bot`, one in `app`) ~30 s, by hand on 2026-11-28.
- A failed entry landed again unchanged costs its batch a bisect each time; a guard needs its `Landing-Source` in the
  journal. Not designed.
- Whether git's gc can prune a candidate mid-batch: `refs/landing/batch/<id>` holds the tip, and so every candidate
  below it.
- Batches (backlog/landing-batches.md, landed): the confirm's and a bisect probe's cap is the whole verify's, not what
  is left of `run.budget`; an alone batch that ends with no outcome loses its mark, bounded by tries and the halt; an
  entry built on a member ahead carries that member's change, landing it under its own id if the member is charged; a
  withdrawal asked between the last check and the push still lands.
- Triage: two `land`s on one id - the second waits with no lock on its mark, and a later audit may note "waiter gone"
  for it (a note only; `landing state` says what is true). A failed ref whose candidate is its source,
  landed onto an unmoved main, is aged by the author's older committer date and pruned early.
