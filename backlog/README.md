# Backlog

What will or might happen: one Markdown file per item. `docs/` describes only what is built,
so anything aspirational lives here instead. The rules - including the sanity check before
starting an item - are in docs/conventions.md § Docs.

## Item format

File name: a short kebab-case slug (`wider-doctrine.md`). The slug is the item's ID; refer to items
by file path.

```markdown
---
status: proposed        # proposed | ready | in-progress | blocked | needs-decision | landed | rework
priority: P1 | P2 | P3  # P1 next up, P2 soon, P3 someday
depends-on: [other-slug]   # optional; items that must land first
doctrine: ATP 3-21.8    # optional; the manual this emulates (docs/military-doctrine.md)
stream: claude/<branch>  # while in-progress: the one branch working it
---

# Title

## Why
The problem or gap, and why it matters to the coordination experiment.

## Done when
1. Observable, testable outcomes, numbered - what a test or live run shows.

## In the field
| Signal | Read from | Expect | Window | Revert when |
|---|---|---|---|---|
Read from a telemetry query, a log tag or a `GET /status` field. A row is mechanical when its Read from is one of those
and its Expect a value or comparison the watch computes; any other row is a judgement. Or "none: <why>" for an item with nothing to see in
the field.

## Proven
1. proven: <test or simulation, by name> | not proven: <why, and what would> - one a Done-when number, numbered as it

## Notes
Design sketch, the design itself when there is one (docs/conventions.md, "Docs"), constraints. Optional.

## Questions
1. <question> - options, recommendation, `returns-to: triage | design | build`, then the operator's answer,
   verbatim and dated, after `answer:`

## History
- <date> <event>: agreed, submission n from <sha>, failed or bounced and why, answered, landed, the field's verdict,
  accepted. Appended only.
```

- A landing naming an item has its front matter checked by `commit.sh`: a `status:` of the lifecycle and, while
  in-progress, a `stream:` (docs/conventions.md, "Landing a change").
- `ready` means the design is settled enough to start; `proposed` still needs thinking.
  `needs-decision` names the decision in Notes or Questions - it's the user's call, not an agent's.
- A Question is open while its `answer:` is empty; it holds sessions only on a `needs-decision` item. Questions are
  asked in rounds: a new round's Questions replace the last round's, the answered ones going to History, so the
  Questions an item holds are one round's.
- A round is asked open, every `answer:` empty, and is answered by the commit that leaves none open: that commit is the
  answer's one event. A later edit, the answers' wording included, is not a second; asking again is a new round. After
  the answer's session is started, a round written already answered - its Questions changing in their count or in a
  `returns-to:` - starts nothing and is said, as is setting the item back to `needs-decision`.
- In the field, Proven, Questions and History are written when an item is taken up (the Lifecycle below); an item
  still `proposed` or `ready` may have none.
- Priority lives only in each item's front matter, never in a list here, so it can't drift.
  To see the queue: `grep -l "^priority: P1$" backlog/*.md`.

## Lifecycle

The item is its work's record from agreement to the field, so a fresh session given only its path can take it up. Every
commit for it names it, a trailer a line (docs/conventions.md, "Landing a change"); `git show <sha>:<path>` reads it at
any of them, after it is deleted too.

| From - to | Moved by | Written into the item |
|---|---|---|
| proposed/ready - in-progress | the operator and the first session | `stream:`; numbered Done when; In the field; the operator's words, dated |
| in-progress (design, build, prove, review) | the stream | Notes (the design); Proven; History |
| submitted | the stream, landing it | History: submission n, from <sha>; the commit moves it to `landed`, or deletes it when In the field is "none" |
| failed, the first time | a triage session, started from the item | History: the failure, its classes, cause, the line that reproduces it; the fix submitted again |
| failed, the second time | a triage session that only diagnoses | History; `rework`, or `needs-decision` with a Question |
| bounced | a session that rebases and submits again; not counted | History |
| a question | any session | Questions: `returns-to:` set, `answer:` empty; `needs-decision` |
| answered | a session the operator speaks to, writing the answer verbatim and dated | then `returns-to` is taken up, once for the commit that answered the round |
| landed - verdict | the watch, at the window's end | History: met or not, with the lines it rests on |
| landed - deleted | the watch, when every row is mechanical and met; else the operator accepts and the session they tell deletes it | the evidence in the commit's message |
| landed - rework | the watch: a revert threshold met, or its commit reverted after a deploy clearly worse (docs/watches/garrison.md, step 8), `git revert` through the queue; the revert's commit keeps the item as it stands on main (a revert of the landing would undo its record), sets `rework` and appends | History: the lines it rests on, the revert |
| rework - in-progress | a design session | as the first row |

- What stays true moves into `docs/`, `DEVELOPMENT.md` or the code in the commit that lands the work, so a `landed`
  item holds only how the field will show it works, and its history.
- Queued, verifying, failed and deployed are the queue's and `runs.log`'s, never written into the item.
- Never a third submission after two failures: the item goes back to design or to the operator.
- A partial landing edits the item down to what's left.
- Nothing an item points at is removed before it is deleted: its stream's local branch stays, since only main is pushed.
- Sessions are started from the item by hand; the dispatcher that would start them is backlog/objective-lifecycle.md.
- Only the operator deletes a `refs/dispatch/*` ref, by hand, to let a start that never moved run again.
- An item's change lands with its stream's code: there is no landing of the item alone yet - `tools/ops/record.sh`
  is to come (backlog/objective-lifecycle.md, commit 5b). A stream holding unfinished code asks its question of the
  operator in its own session, and writes it into the item when it lands; a triage that only diagnoses lands the item
  with no code.

## Working through it

"Work on the backlog" is this pass. For each item, highest priority first (P1 before P3; an item whose `depends-on`
hasn't landed waits for it):

1. **Is it still relevant?** Re-read it against the code and `docs/` (docs/conventions.md § Docs, the sanity check):
   already built - check the code, not only the docs; made unnecessary or overtaken by another item; its design still
   fitting the module boundaries and the doctrine as they are now.
2. **Obsolete:** delete the file. **Done:** move it on as the Lifecycle says. Where part is built, write what's true
   into `docs/` and keep what's left.
3. **Relevant:** build it, test it (unit tests; a live run where its "Done when" asks for one), write what's now true
   into `docs/`, and move the item on as the Lifecycle says, or trim it to what's left. Each item its own commit, its
   docs made current in it.

An item `landed` waits for the field's verdict, and one `in-progress` whose `stream:` is another branch is that
stream's: the pass reads both and changes neither.
4. **A question only the operator can answer** (a design choice, a priority, money or another person's time): note it
   with the item and go on to the next. Don't stop to ask.

When every item has had its turn, end with what was removed, built and trimmed, and the questions - each naming its
item and what the answer would change.
