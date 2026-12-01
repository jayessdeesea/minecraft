@AGENTS.md

# Claude Code only

`AGENTS.md` and `docs/` hold every rule of the project and name no tool, so another assistant or editor reads the same
rules. What is wired for Claude Code alone lives under `.claude/` and is listed here; none of it states a rule.

| What | Where | For |
|---|---|---|
| Backlog pass | `.claude/skills/work-on-backlog/` | The procedure of [backlog/README.md](backlog/README.md), as a skill. |
| Garrison watch | `.claude/loop.md` | What a bare `/loop` runs: points at [docs/watches/garrison.md](docs/watches/garrison.md) and the goals file. `/loop` with a prompt ignores it, so that prompt names both. |
| Launcher | `.claude/launcher.md` | The scheduled task that runs a pass of the garrison watch every 30 minutes, `tools/ops/launch.sh` in its own worktree: its cron, model and prompt word for word. |
| `refactor-implementer` | `.claude/agents/` | Writes one behaviour-preserving refactor in its own worktree; never commits. |
| `field-tracer` | `.claude/agents/` | Read-only: one symptom, live or in a failed simulation, down to its cause and the test that would pin it. |
| `equivalence-reviewer` | `.claude/agents/` | Read-only: looks for the input that breaks what a diff claims - no change of behaviour, or the rule it states. |
| `garrison-checker` | `.claude/agents/` | Read-only: one read of the running garrison, a page back. |
| `rule-designer` | `.claude/agents/` | Read-only: the rule to set for a behaviour with none, its rows and its one home. |
| `designer` | `.claude/agents/` | Read-only: a change's design before any code - its types, state, pure decisions, commits, the operator's decisions. |
| `behaviour-implementer` | `.claude/agents/` | Writes one change of behaviour from a design, rows first, in its own worktree; never commits. |
| Agent ledger | `C:/mc-state/garrison/agent-ledger.md` | A line a run: what each agent cost and whether it held; a launcher session's agents name its token, and its token cap reads the transcripts, not this. |
| `adversary-tester` | `.claude/agents/` | Tests only, in its own worktree: hunts the input whose answer breaks a written rule, pinned as a row with today's answer. |
| Denied edits | `.claude/settings.json` | The operator's `garrison.args`, and the landing queue's state under `C:/mc-state/landing/`. |

## Delegating
- One writer to a worktree: the session whose stream it is, which lands it (docs/conventions.md, "Landing a change"). An
  agent that writes does it in its own worktree and reports; its diff is reviewed, brought over when that stream has no
  landing in flight, and landed alone.
- A design an agent returns goes into its backlog item (a new item if there is none), in the stream that asked for it; work held back is a local
  `held/<name>` branch. Neither is kept only in a file under `C:/mc-state` (docs/conventions.md, "Docs").
- Every diff is reviewed by `equivalence-reviewer` before commit, given the diff and its claims part by part, not the
  reasoning behind them. A diff of some size is saved first (`git diff > <scratchpad>/prereview-<commit>.patch`): the
  same diff given to another model is how the reviewer's model is chosen.
- A live check is `garrison-checker`'s; what the force should do where it has no rule is `rule-designer`'s to
  propose and the operator's to say.
- Every agent run is a line in the agent ledger when it reports: the date, the agent, its model, tokens, tool calls
  and minutes as its completion gives them, what it was asked, and the outcome - a reviewer's findings confirmed of
  findings raised, whether a tracer's cause held, whether an implementer's diff passed review and verify first time.
- `field-tracer` takes one symptom each; two or three at once at most.
- `adversary-tester` is given a target and where its rule is written; what it finds with no rule to judge by is a
  question for the operator, not a test.
- No agent commits, pushes, deploys, sends the garrison an order, lands a change, or writes under C:/mc-state/landing/.
- Design before build (operator, 2026-11-26, from the ledger: building first cost ~1.7M tokens in held work in a day): a
  change of behaviour that touches shared state - the register, which ground or chunk a squad works, counts, a
  scheduler, what an echelon owns - is `designer`'s first, the operator's decisions taken, then `behaviour-implementer`'s.
- Two review rounds at most: a second pass checks only what the first raised; if it still finds faults, the change goes
  back to `designer`, not round three.
- The reviewer's model by the kind of change: a pure refactor on Opus, its moves undone mechanically and diffed token by
  token; a change of behaviour or a design on the top model.
- A canary is read at the window of [docs/watches/garrison.md](docs/watches/garrison.md), step 8, named in the brief.
- The ledger's tokens are per run (a resumed agent's round, not its running total), and the orchestrating session's own
  use is a line when the session ends.
- The orchestrating session reads agents' summaries, never their diffs or logs whole; a task of its own goes to a session
  of its own with a written brief, which lands its own change: one landing in flight a worktree, their order the queue's.
- Models (operator, 2026-11-25): the session that orchestrates runs on Opus; `refactor-implementer`, `adversary-tester`
  and a symptom's first `field-tracer` on Sonnet; a launcher run on Sonnet (operator, 2026-11-29);
  `behaviour-implementer` on Opus; `equivalence-reviewer` on the top model for a change of behaviour (on Opus for a
  refactor, above), and so a second trace of a symptom the first didn't explain, `designer`, or the design of a new
  rule, as an agent with a written brief (`model: fable`).
  For now the top model's agents run on Opus, set in their files, until the operator restores it (operator,
  2026-11-27: tokens short).
  One task a session, from the operator's words, a written brief or a backlog item, ending by [docs/conventions.md, "Retiring a stream"](docs/conventions.md#retiring-a-stream).
