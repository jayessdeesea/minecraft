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
