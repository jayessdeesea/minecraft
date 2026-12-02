# Conventions

The rules for changing this project, and why: how it stays legible, failing loud, standard formats,
docs and backlog, and working without guidance.

## How this project stays legible as it grows

Four tenets about maintaining the project's own self-model, not about Minecraft or AI specifically:

1. **Context economy: each fact gets exactly one authoritative home.** AGENTS.md is loaded whole
   on every interaction, so it holds only the objective, the few rules every change needs, and
   pointers to the docs that hold the rest - loaded when a change needs them. The enemy isn't
   length directly, it's *duplication*: the same fact living in two places that can silently drift
   apart. Where two docs both state a fact, one becomes its home and the other points to it.
2. **Every organizational boundary needs an explicit owner, not just a description.** Borrowed from
   RACI's spirit more than its letter — not every boundary needs all four roles, but every place two
   pieces of code could plausibly both claim responsibility for the same fact or decision needs an
   explicit answer to "which one actually owns this." The Maven module layout
   ([architecture.md](architecture.md#maven-module-layout)) and the protocol pipeline's plane/tier
   table ([protocol-pipeline.md](protocol-pipeline.md)) are both instances: each states
   not just what a piece does, but where the line is when two pieces seem like they could both do
   it. Prefer boundaries a build enforces over boundaries that only exist in prose — `ArchitectureTest`'s
   ArchUnit rules make the module boundaries real, not aspirational; a rule that only lives in
   a paragraph can rot silently the moment someone doesn't re-read it before writing code that
   crosses it.
3. **Revisit a structural decision when real pressure appears — not preemptively, and not never.**
   The test is always the same: is there a specific, present-tense thing forcing the change (a test
   that can't be written without it, a rule violated more than once for good reasons, a real reuse
   need *today*) — or does the new shape just sound cleaner in the abstract? Only the first is a
   reason to act. See the Maven module layout ([architecture.md](architecture.md#maven-module-layout)) for this
   test applied to a concrete case (when a package graduates into its own module).
4. **Record the lesson, not the expedition.** A doc should state what's true now and, only when
   the discovery method itself is reusable elsewhere, that method — not the blow-by-blow of the
   specific investigation that got there. Test before writing:
   delete every sentence describing a specific attempt or dead end — if a future reader loses
   nothing they'd act on, it was history, not knowledge, and shouldn't have been written down.

## Source files stay under 1000 lines

The operator's (2026-11-18). A file past 1000 lines holds more than one responsibility, and the
next change lands in it because it's already there - the way the soldier runner collected the
leaders' decisions. `ArchitectureTest.sourceFilesStayUnder1000Lines` enforces it as a ratchet: a
file already over the limit is listed with its present length, may only shrink, and comes off the
list once under; a new file over the limit fails the build. What's left to split is
[backlog/split-oversized-sources.md](../backlog/split-oversized-sources.md).

## No fallbacks — fail loud, not gracefully-wrong

Tenet, not a suggestion: when something is ambiguous, missing, or violates an invariant, the
correct response is to fail immediately and visibly — not to silently pick a plausible-looking
default and continue. Two reasons, from experience, not just principle:
1. A fallback path is by definition rarely exercised, which means it's rarely tested and often
   subtly broken by the time it actually triggers — "not well-paved" in exactly the way a
   rarely-driven road develops potholes nobody's noticed yet.
2. A fallback that "works" by picking something reasonable also *hides* the fact that a real
   decision needed to be made and wasn't. The underlying problem doesn't get fixed — it gets
   papered over, usually until it resurfaces somewhere much harder to diagnose than where it
   actually originated.

**Concretely, once `command-ai` has more than one Spring bean satisfying the same interface**
(multiple `ChatModel`s, multiple strategy implementations, etc.): never use `@Primary`. It
silently resolves ambiguity by picking one bean as the default, which means a bean added later can
silently steal precedence at every injection site that didn't ask for something specific — with no
compile-time or startup-time signal that anything changed. Use `@Qualifier("beanName")` at every
injection point instead: an ambiguous or missing qualifier fails to wire at all, loudly, at
startup — exactly the failure mode we want, and exactly the opposite of `@Primary`'s silent
default. `command-ai`'s two `ChatClient` beans (`squadLeaderChatClient`, `generalChatClient`)
are the live instance: each injection site names its bean.

**This is also why every resource-exhaustion guard in `protocol` terminates the connection rather
than skip-and-continue** (docs/protocol-spec.md § 8): an oversized frame, a compression bomb, or NBT
nested too deep is a violated invariant, not expected gaps. Skipping
one and hoping the byte stream resynchronizes isn't just against this tenet — for the frame-length
case specifically, it's *provably unreliable*: our framing has no resync mechanism, so guessing
how many bytes to discard risks silently misinterpreting everything that follows for the rest of
the connection. That's a fallback that "doesn't always work" in the most literal, dangerous sense.

**Contrast with `UnknownPacket`, which looks similar but isn't the same category of thing.** An
unrecognized packet ID is not a violated invariant — it's a known, catalogued gap in *our*
implementation (Play's catalog is deliberately incomplete right now), not evidence the connection
itself is broken. Continuing past it is safe because the frame decoder already isolated exactly
how many bytes it occupies — no guessing, unlike the frame-length case above — and it's loud, not
silent: every occurrence is logged (docs/protocol-spec.md § 3.4), specifically so the gap gets
noticed and closed, not forgotten. The question that actually matters isn't "did we continue past
an anomaly" — it's "is this an *expected, tracked* gap that's *provably* safe to skip, or a
violated invariant we're guessing our way past?" Only the first is legitimate to continue through.

**Loud is not dead: a request fails, the app recovers.** Think of a website: one request fails
the moment an assertion does, and the server goes on serving the next. Here the request is a tick
- one soldier's, one squad's orders, one model call. A periodic task that throws - the squad loop, a
soldier's tick - is cancelled by its executor for good, which is the quietest failure there is:
one line in the log, then soldiers working their last orders with no squad leader or platoon leader. So
every periodic task runs guarded (`app.Faults`): a fault is logged with its stack trace the first
time, counted after that and raised as an alarm once a minute while it lasts, its recovery said,
and every fault since the last dawn is in the AAR. The force's own faults are incidents of the telemetry - the first
failure a row as well as its stack in the log, the alarms and the recovery rows alone; the sink's own stay lines of
the log, since the store they'd be rows of may be the fault. A guarded tick that runs through is a recovery,
whatever it did; a task that reports its own outcome can say it had nothing to try (`Faults.untried`,
as the telemetry sink's flush does), and then its fault lasts, and is alarmed, until a try succeeds. A fault
that is its input's and not the task's - an event the sink can't write - is named by its kind, never by its
content, and is never said to recover: it stands for the run, alarmed at most once a minute - when it happens
again a minute or more after its stack or its last alarm. Each
squad's orders are guarded on their own,
so one squad's fault leaves the other its orders. The next tick starts from the world and the
chain of command as they stand, so carrying on guesses nothing - unlike a fallback. A JVM
`Error` isn't caught.

## No mutable global state

State lives in objects that own it, handed to whoever needs it - by Spring's constructor
injection in `app`, by constructor arguments everywhere else - never in a static field or a
singleton reached from anywhere. What a class depends on is then in its constructor, its state
is visible where it's made, and two of it can run side by side: two soldiers, two squads, two
tests. A static field is a constant. The one standing exception is the generated registries
(`BlockClassRegistry`, `ItemClassRegistry`, `HostileMobRegistry`): data generated from the pinned
server, filled once when their class loads and only read after, so they behave as constants.

## Work is named: nothing is "the" anything

Every piece of work is a named objective or mission, and what's known about it hangs off that name (operator,
2026-11-23: there may be an objective to flatten something, but there is no global "what are we flattening" - that is
the wrong abstraction; everything is named). A field that answers "the ground to flatten", "the camp's mine", "the
tree chunk", "the farm squad" is one thing where the force has many: it makes a second one wait for the first, or be
taken for it. Live, one ground to flatten held three missions behind a fourth, and a mineshaft near the camp was taken
for the camp's mine and never cut. So:
- State about work is kept by the work's name - its mission and step - and reached through it, never through a field
  for "the current one". Two of anything can then go on at once: two flattens, two mines, two farms.
- A squad's task says which named work it is on; what a soldier does is derived from that, not from where the squad
  stands or which site is nearest.
- The same holds for methods: one that needs state takes it from the named thing it's given, not from a static or a
  singleton (the section above). A static method with no state - a pure function over its arguments - is fine
  (operator, 2026-11-23: only static state).
What stands against this today, to be brought to it: backlog/named-work.md.

## Tests run in parallel

Every test class and method runs concurrently (`junit-platform.properties`, in `app` and `bot`),
four at a time - the dev server and the garrison share the machine, and at a thread a
core the server's watchdog killed it for a 60-second tick - so a test is written to share nothing
with another:
- **No mutable static state** (above), in tests or in the code they run.
- **Each test owns its world:** its own `SimClock`, `SimServer`, runner and chain of command, and a
  `@TempDir` for anything on disk - never a fixed path, a working-directory file or a system
  property.
- **Each test owns its events:** a `RecordedEvents` of its own, given to its chain of command.
- **Each scenario owns its log:** each simulation test class names the scenario in log4j's
  `ThreadContext`, and `log4j2-test.xml` routes its lines to `app/target/sim/<scenario>.log`. A
  scenario's whole run is on its test's thread (`SimClock`), so the name follows every line.

So the suite takes about as long as its slowest tests, not the sum of them. A test class that takes
ten seconds or more is tagged `@Tag("slow")`: the simulations, the stuck evals, the combat matrices.
While working on a change, run its own tests (`-Dtest=...`) and the quick tier - everything not
tagged slow, `tools/ops/quick.sh`; the whole suite gates every landing of what runs ([Landing a change](#landing-a-change)).

## Landing a change

A change reaches main one way: through the landing queue (module `landing`). Work comes in streams - an idea, a
watch's run - each in a session and a worktree of its own, serial within; streams meet only at the queue, which takes
what is queued as a batch, the oldest first, up to `batch.max` in the config (8, the default and the most; 1 turns
batching off, every entry a batch of one), and reruns a red's failing classes before it charges anyone unless
`batch.confirm=false` (default `true`; off, a flake charges an innocent). The queue runs only from its installed jar (`C:/mc-state/landing/`), never from
a worktree's own tree: a stale branch would bring its own gatekeeper.

**To land**, from the stream's worktree: `sh tools/ops/commit.sh <message file> [--timeout <minutes>]` (on a branch
older than the queue, `sh C:/mc-state/landing/land.sh`, the same). It commits the tracked changes - `git add` new
files first - squashes all the branch has that main has not into one commit under that message, queues it and waits.
The integrator - whoever holds the kernel's lock on `integrator.lock`, started by the scheduled task `mc-landing` and
no session's child - builds that change on main as main then is, verifies the result with the whole suite
(`tools/ops/verify.sh`) in a worktree of its own, and pushes the commit it verified, nothing read back. Landed, the
branch is moved to the landed commit. `[--detach]` queues and returns at once, 0 once queued, with `landing state <id>`
to read it by; it never moves the branch to the landed commit.

A batch stacks its members, each its own commit with its own `Landing-Id`, on the one before it, the first on main; only
its tip is verified with the whole suite, and a pass lands them all, main linear. A member clean on main but in conflict
with one ahead of it is held for the next batch (`Held`, the files and the members ahead named), no try. An entry that
changes the gate (`tools/ops/verify.sh`, a `pom.xml`, a `junit-platform.properties`) goes alone, and so does one whose
last batch came to no verdict or whose last two batches running were flakes; a leading run of exempt entries is a batch
of its own, with no verify. A red tip naming failing classes is first rerun on them, the same tip (the confirm, under
the whole verify's stall limit and cap floor): a pass is a flake - a `Flake` journaled, no one charged, no strike or
try, and the members formed again with whoever queued meanwhile. A red that stands, or a red naming no class (nothing to
rerun), is bisected over the members' prefixes on the classes that failed - on a build alone when it named none - and
the first red prefix's last member is the culprit: it fails, exit 1, and the rest join the next batch with the whole
suite, uncharged. A red on other classes mid-bisect is red all the same, with no confirm there. With no verdict - the watchdog ended a probe, a run
died mid-probe, or the tip red naming no class builds - no member is charged: a fault names the batch
(`NO_VERDICT` where no probe's fault said it) and each member goes next alone, where red is final. Main moving under a
batch's push charges no member either; three running halt the queue. A member withdrawn mid-search ends the batch and
the rest re-form. The search is `landing.Culprit`'s, read from the journal, so a batch a crash left open after its first
probe is taken up where it was; one with no probe yet is formed again. Whether a batch confirmed is read from its
probes, so one formed under either setting of `batch.confirm` is taken up under the other. A batch of one is an entry
alone, as before batches, but for the confirm: a red that stands, or names no class, is charged at once - at once with
no confirm when it went alone - and its tries and strikes fold as they always did. One left open past its whole red is
taken up in its confirm; any other left open is formed again, a new attempt. A worktree has one landing in flight: `land` run again while it is unsettled
waits on it again - a detached one answers 5 instead - and what was changed meanwhile is the next landing's. After a landing a branch is brought up by
rebase only, never a merge.

A change for a backlog item names it in its message, a trailer a line in the message's last paragraph with its other
trailers - `Backlog-Item: backlog/<slug>.md` - so the item is found from the commit; the squash adds its own trailers
to that paragraph. A trailer above a later paragraph is not one. `commit.sh` checks such a message before anything is
committed or queued: each item it names is under `backlog/` and at the commit - in the index, or at HEAD and deleted
by the change - and its front matter, closed by a second `---`, has a one-word `status:` of the lifecycle and, while
in-progress, a `stream:`; one that is not, an empty value, or any `Backlog-Item:` line git does not read as a trailer,
is its exit 7, none of landing's. `--detach` with no item is its 2.
That one rule is the whole check (backlog/objective-lifecycle.md holds the fuller one, until hand-overs show what it
needs); a message with no `Backlog-Item:`, or a branch whose `commit.sh` predates it, is not checked.

A change to nothing built, run or tested lands without the suite (operator, 2026-11-28): when every path the candidate
changes on main - a move counted as its deletion and its addition - is under `docs/`, `backlog/` or `.claude/`, or is a
root `*.md` or `LICENSE`, the integrator journals its `Verified` with `exempt` saying so and pushes it; nothing is
added to the verify history. Any other path is the whole suite. The list is `landing.Exemption`'s and names only what
is exempt, so a new tree is verified until it is named there; a test that comes to read an exempt tree takes it off. A
journal with an exempt `Verified` in it is unreadable to a jar from before the exemption (exit 6, nothing written), so the
install is not rolled back past it.

The verify is watched. Fifteen minutes with nothing new in its log ends it (`VERIFY_STALLED`); its cap ends it however busy
(`VERIFY_TIMEOUT`) - the larger of ninety minutes and twice the expected total, held to what is left of the run budget
when the attempt starts; with less than ninety minutes left no attempt starts, and the next run takes it up
(`landing.Integrator.cap`). Either twice fails the entry. An ended verify's log is kept as
`verify.killed.log`, a thread dump of each JVM in its tree appended before the kill (`jcmd <pid> Thread.print`, 20 s
each): what tells a deadlock from a wait. While it waits, `land` says where its entry is - who is ahead, the module and
test classes done, how old the last output is, and the percent done and time left, measured against the last five verifies that passed (before
one has, counts only) - when that changes and each minute. A verify over 1.25 times its expected time is an `[Overrun]`
on the task's log, naming the modules over their own; it ends nothing.

| Exit | The answer | Then |
|---|---|---|
| 0 | Landed, and nothing more in the worktree; or detached, queued | The branch is the landed commit; detached, it is at its source - read the entry by `landing state <id>`. |
| 1 | Failed: the verify failed - red again on a rerun of its failing classes, or with no rerun: none named, the entry gone alone, or `batch.confirm=false`; in a batch, it is the culprit - stalled or ran past its cap twice, main moved under its push three times, or five attempts had no outcome | The commit stays where it is - nothing is taken back. Fix and land again. |
| 2 | Usage, or nothing to land: the change is main's already | |
| 3 | Bounced or withdrawn: it conflicts with main (the files named), carries a change that landed since its base, holds a merge commit, has a message with a `Landing-Id` already in it, or is malformed; or the replay onto its last landed change could not be made | Rebase onto `origin/main`, land again. |
| 4 | Halted: the queue attempts nothing; the entry stays queued (a detached `land` onto a halted queue is 0, the halt said) | The operator's to resume. |
| 5 | Land again: still queued at `--timeout`, landed with more in the worktree since, landing was reinstalled under the wait, or detached while this worktree's last submission is unsettled (nothing committed) | Run it again. |
| 6 | Landing itself failed - not installed, a fetch, anything thrown; the entry, if any, may still be queued | `landing state <id>`. Never read as 1. |

The table is `landing.ExitCode`'s. An entry is charged only for its own faults; the integrator's - three running, a
fetch's aside, main moving under a batch's push among them - halt the queue and fail no entry, and a flake is no one's:
its waiter waits on.

`landing <command>` is `java @C:/mc-state/landing/landing.args <command>`: the args file names the installed
`landing-<sha>.jar`, its one home.
- `landing audit` - checks the invariants below: 0 clean, 1 with a `[Fault]` line for each one broken, and
  `[Fault] HALTED: <reason>` for a halt in force. Each is journaled once, and only when the audit holds the lock; an
  audit that finds the lock held notes "I7 not checked" and says nothing of a halt. Run at the start and end of every
  integrator run and at the start of every watch's pass. Under the faults it notes, never journaled nor counted against
  its exit, one line each, what of the last 24 hours a watch should look into: `note: [Triage] <at> flake: batch <b>,
  <candidate> red whole, passed on [<classes>]`; `note: [Triage] <at> no verdict: batch <b> of <n>: <the fault's first
  line>` for a batch of more than one (a batch of one's is its entry's strikes, as before batches); and `note: [Triage]
  <at> waiter gone: <id> charged in batch <b>, landing state <id>` for a culprit no `land` heard charged - killed, ended
  by its timeout, or queued with none. A waiting `land` marks its entry as `waiters/<id>` beside the journal, made at
  the queueing, locked while it waits and deleted once it has said how the entry settled; a mark there and unlocked is a
  waiter gone. A detached `land` leaves its mark unlocked, so a culprit it queued that is charged is noted; a detached
  entry's bounce or failure otherwise shows only in `landing state` (until the dispatcher). A submitter from before
  the mark makes none, so its culprits are not noted.
- `landing state <id>` - an entry's state, as a waiter's exit, and where its verify is: the line a waiter says (a member
  of a batch of more than one names the batch and its place in it), then each fault journaled about the entry or about
  a batch of it that names no entry; then each batch the entry was in, oldest first - its members and what became of
  each (landed, charged, withdrawn, queued again and why, or still in the search), its probes in order with scope,
  tests, answer and the kept log's path, a flake if it was one, and for the culprit it charged the line that reproduces
  it: `git checkout <candidate> && VERIFY_SCOPE=tests VERIFY_TESTS=<its failing classes> sh tools/ops/verify.sh`, or
  `VERIFY_SCOPE=build` when the red named no class. An entry from before batches gets no batch lines.
- `landing state --json [<id>]` - the queue as one line of JSON, for a reader that reads no journal (the dispatcher):
  `{"version":1,"at","main","halted","entries":[...]}`, `halted` the halt's reason or null, and each entry
  `{"id","submitted","state","reason","detail","named","culprit","candidate","builtOn","items"}`, every field present:
  `named` and `items` an empty list where there is none, any other field null; one line, ASCII alone, anything outside
  it escaped as `\uXXXX`. `state` is `QUEUED` (also once its last batch is over and it waits to be stacked again),
  `VERIFYING`, `LANDED`, `FAILED`, `BOUNCED` or `WITHDRAWN`; `reason` the failure's or bounce's; `detail` a failure's;
  `named` a bounce's files or commits; `culprit`, for one charged in a batch, `{"batch","candidate","failing",
  "reproduce"}` - the reproduce line above, its one home `BatchView.reproduction`, null when no probe of its candidate
  was red; `candidate` its last attempt's, main's commit once landed, null for every bounce; `builtOn` the main its
  batch was formed on, or for a bounce the last main seen before it; `items`
  its `Backlog-Item:` values in order - from its request while unsettled, main's commit once landed, its `Failed`,
  `Bounced` or `Withdrawn` after (which keep them on the journal's line, none for a malformed request's bounce or a
  record written before they were kept). With no id, every entry unsettled and every one submitted in the last 14 days,
  oldest first. Read without the lock, as `state <id>` is, but main only as the integrator last fetched it - no fetch of
  its own: an entry pushed whose fetch after the push failed reads `VERIFYING` or `QUEUED` here while `state <id>`,
  which then fetches for itself, says landed. A batch of one ended by a fault that does not take it up again reads
  `VERIFYING` until it is formed again, though nothing verifies. Stdout is the JSON alone and 0; an error goes to
  stderr and is 6.
- `landing withdraw <id>` - asks the integrator to take an entry out, a bad one that halts the queue included.
- `landing resume <reason>` - lifts a halt; the next run attempts at once. The operator's.
- `landing adopt <sha> <reason>` - accepts a commit that reached main from outside the queue, which is a `[Fault]` at
  every audit until then. The operator's.

Where the queue's facts are, each with one writer: a request is the ref `refs/queue/<id>` (the submitter creates it,
the integrator deletes it); batches, attempts, probes and their answers, verifies, failures, bounces, faults and halts
are lines of `C:/mc-state/landing/journal.jsonl`, written only under the lock and kept whole - a batch's are its
`Batch`, each member's `Attempt`, its `Probe`s and their `Probed`s, then each member's `Verified` and the push, the
culprit's `Failed`, or a `Flake` (the tip red whole and passed on its failing classes); a `Held` before its `Batch`; every fault from the `Batch` on naming the batch, and, in a batch of
more than one, no entry; landed is a fact of main - the commit carries `Landing-Id: <id>` - and
nothing is recorded after the push. An entry's state is computed from those (`landing.Entries.state`), never stored; a
trailer on main wins. An `Attempt` in a batch of more than one is no try, nor one a `Flake` ended. A batch of one left
open by a crash or a fault is not taken up again, but in its confirm: the next pass forms its entry anew on main as it
is then, so its tries and strikes are an entry's alone. `refs/landing/batch/<batch>` is the last batch's
tip, set as it forms and gone when the next forms. `refs/landing/failed/<id>` is a culprit's candidate, set just before
its `Failed` - a batch of one's included, replaced if it is charged again - so it can be checked out and rerun: kept
while main holds an item its commit's `Backlog-Item` trailers name (as git parses them: the message's last paragraph,
so one above a later paragraph names none and gets the 14 days), else 14 days from its last `Failed` - or, with no
`Failed` in the journal (compacted, or a run that died before the charge), from its candidate's committer date. A ref
git will not write is said, and the charge stands. Each answered probe's Maven log is copied
to `probes/<batch>/<n>-<scope>.log` beside the journal (`1-whole.log`, `2-tests.log`, ...), through a part file moved
into its name, after its `Probed`; `verify.log` and `verify.killed.log` are as they were. The last ten batches'
directories are kept. After a run's last pass, before its closing audit - never inside a batch - the integrator prunes,
by its own clock: the probe logs to the last ten batches' (and any part file), the failed refs by their item or 14
days as above, and a waiter's mark no waiter holds of an entry submitted 14 days ago or more. A prune that fails is
said, and changes nothing of the run: its exit, journal and halts. The running verify's progress is `verify-progress.json`, naming its
batch and members, written by the lock's holder, there only while a verify runs; the last five verifies that passed
are `verify-history.json`, written by the lock's holder after each whole-suite pass. Both are witnesses: one that cannot
be read is said once and the queue goes on without it.

The invariants, K the commit of the journal's last `Cutover` (with none, the audit notes that I1 to I3 and I8's hook
are not checked):

| # | Invariant | Check |
|---|---|---|
| I1 | Main is linear | No commit in `K..origin/main` has two parents |
| I2 | Every commit in `K..main` has exactly one `Landing-Id`, and the journal holds `Verified` for that id with that commit, or `Adopted`; the last commit of each batch's run on main had a whole-suite `Probed` pass, or every landed member of that batch is exempt | The commit fixes its parent: verified on the main it landed on; a `Verified` from before batches is held to the first clause |
| I3 | No id is on two commits of main | Trailer scan |
| I4 | At most one settled record an id; none for an id on main; no `Attempt` after a settled record | Journal fold |
| I5 | Records of two integrator runs never interleave | Each record carries its run's token |
| I6 | Main is never rewound | Each `SeenMain` is an ancestor of the next |
| I7 | `refs/queue/*` are the unsettled ids; with the lock free and no halt, no ref sits 30 minutes with nothing journaled | Refs against the fold |
| I8 | The pre-push hook is installed with the installed hash; the jar's last `landing/` change is main's | File hash; `git log -1 <landing.args's jar> -- landing` |
| I9 | A batch's records are its own: every `Attempt` naming it is of a member its header lists, in order; every `Probe` names a candidate of the batch last formed; no record names a batch after a later `Batch`; `refs/landing/batch/*` is at most the last batch's | Journal fold; the refs only while no integrator is mid-step |

A change under `landing/` takes effect at a reinstall (`tools/ops/install-landing.sh`), not when it lands: I8 says so
until then. A reinstall never waits: the install writes `landing-<sha>.jar` beside the others and replaces
`landing.args` whole; a running process keeps the jar it started from, and a jar none holds is pruned at a later
install. A waiter on an older jar that meets a line it cannot read answers 5, its entry still queued. The pre-push hook is `tools/ops/landing-pre-push`, copied as `pre-push` into the shared hooks directory
(the main checkout's `.git/hooks`), its SHA-256 written as `hook.hash` in `C:/mc-state/landing/config` by the operator:
a change to it takes effect when copied and its hash written, and I8 says so until then.

## Retiring a stream

A stream - a session and its worktree - is retired only when everything it started has settled, so nothing is lost
with it and no one has to ask what was left:
- each change it made is on main, or was given up: its commit or edits dropped from the worktree, or kept on another branch
  its last message names;
- nothing it started is still running: a landing, a background job, an agent;
- its worktree holds nothing else: `git status` clean, and no commit that is not on main in content (a change that
  answered 2, already main's, is rebased away);
- what it found that the next reader needs is written in that reader's place - a watch's in its watch log, the rest
  where [Docs](#docs) puts it;
- every follow-up is a backlog item or another stream's task, never only a sentence in its last message.

Until then its last message lists what is outstanding, each item with who acts next: the stream itself, the operator,
or another stream. A stream that is done ends with the line `Done: nothing outstanding.`

A stream ends at submission when its landing names its item: `commit.sh <message> --detach`, the message carrying
`Backlog-Item:`, queues the change and returns, and once the item's History names the submission the stream may retire
with it in flight. Its failure is not the stream's: it is triaged by a session started from the item (backlog/README.md,
"Lifecycle"), by hand until the dispatcher (backlog/objective-lifecycle.md) starts one, and `landing state <id>` is where
it is read. A landing with no `Backlog-Item:` is its stream's to the end, as above.

## Check the outcome of what the force is sent to do

A task sent to produce something - a night's mining, a wood party's trip, a smelt, a draw for
armour - is checked when it ends against what it should have produced, and a miss is dug into
until its cause is known, not let stand (operator, 2026-11-16: "if we send people to do something,
like mine, and they don't return with results, we need to dig into why"). A task that can't
produce any more says so - a mine dried up is reported, not read as DONE night after night. Live,
the keep's mine read DONE for days on about 18 ores in all, and copper for four soldiers' armour
sat in chests no draw looked in; nothing said so until the operator saw soldiers without armour.
Each such task has a model of perfect - the flatten's level: its blocks over the crew's best dig
rate (`command.LevelPace`); the mine's night: ore for the tunnel cut at its depth; a farm: wheat per
plot per growth; a grove: logs per tree per regrowth - and its outcome is said as a share of it.
Under 90% it's SHORT, says where the time or the yield went, and the biggest loss is traced to a
soldier and a cause before it's taken for the ground's: live, the flatten's levels read 3% with
"waiting, no rectangle" 65% all evening, taken for sparse hilltop levels, while the one builder the
level was dealt to went back and forth between two steps for two minutes. A check is a logged
`[Outcome]` line (the flatten's is its `[Keep] pace` line), read in every live check with the
alerts.

## An expected time flags; it never finishes

Anything with an expected time - a verify in the landing queue, a soldier's act awaiting the server's answer - that
takes longer than 1.25 times its expected time is an `[Overrun]` line with the expected and the actual time, a
soldier's also marked on its `act` row (operator, 2026-12-01: an expected time says something is wrong and is dug into
later; it never says an act is done). A soldier's overrun is an answer confirmed late: one refused or never answered
is its step's fail line instead, and the share of overruns is of the confirmed. It ends nothing: only a deadline
fails a wait, and what ends an act is the world's answer.
The rule is `command.Overrun`'s, strictly over (`ticks > 1.25 x expected`); `landing` stands alone, so it keeps its own
copy of the factor (`VerifyEstimate.OVERRUN`), and `ArchitectureTest` holds the two equal.

## A contact met live is a row first

What a soldier does on contact is one pure function (`bot.Contact.respond`), and `bot`'s `ContactEvalTest` is the table
of its answers: a row a combination of weapon, armour, health, hostile and ground, with the response it gives. A
contact incident whose combination isn't in the table is added as a row, with what the code answers today, before
anything is fixed (operator, 2026-11-24: as more combinations are found they join the eval suite). The fix then flips
that row's expectation in its own commit, so the diff shows which answers a change moved and that no other did. A
combination that only a table row holds is also one a later change can't break unseen. What the answers should be is
backlog/engagement-rules.md's.

## A retry changes something
Trying again what just failed, the same way, expects a different outcome for no reason (operator, 2026-11-23). A
routine whose try fails does something different with the next, from a ladder it climbs in order:
1. **Wait, a little longer each time, and not in step with the others** - `bot.supply.Setbacks`: the target left
   alone twice as long at each failure; given a salt - whose it is - each wait is lengthened by up to a quarter, so
   several failed at one thing don't come back as one. A depositor's waits are salted by its name (`Depositor`).
   `SquadState.relieved` leaves a soldier off a task it stalled or CANTCO'd on (unsalted for now).
2. **Another target** - the next cell, another chest, another stand, a different way round. A stand somebody's in is
   taken (`SoldierErrands.standTaken`); a trip that put nothing in isn't made again with the same load (`Depositor`).
3. **Another means** - what would make the try work: build the chest that's wanted, clear what's in the way, draw
   what's short, throw out what fills the pack.
4. **Ask for help** - CANTCO up the chain with the reason and the count (`Setbacks.stuck`), for its leader to give
   the work to someone else, or change it.
5. **Give it up, and say so** - work nobody reaches is left and named, not handed round: a flatten's slope columns
   out of reach (`FlattenMeasures.SLOPE_PATIENCE_MILLIS`).
And the count is said: four failures running at one target is a `[Retry]` line, again at each doubling; four trips
running that moved nothing an `[Outcome] loop`. Whoever watches the garrison digs into each
([watches/garrison.md](watches/garrison.md)). Live, on one day: a soldier dug a block and walked 38 blocks to a chest with it, 33 times; ten
soldiers went round each other at one cell by a full chest; nine columns of a slope nobody could reach were handed
from one soldier to another every two minutes for five hours.

## Profile every sixteenth commit

When the commit count on main has reached a multiple of 16, the live garrison is profiled before the
next change is started (operator, 2026-11-15), and the worst offenders are fixed where it makes sense to.

**Due until taken** (operator, 2026-11-29), the profile and the refactor pass alike. A count is reached by the
commit that stands at it - each member of a batch is a commit of its own, at a count of its own - and what it makes
due stays due until a commit on main marks it taken, with a trailer in its message's last paragraph - beside its
`Co-Authored-By`, as a `Backlog-Item` is ("Landing a change"): `Schedule:
profile` on the commit of a profile's fixes, or of its write-up when nothing it found makes sense to fix; `Schedule:
refactor-pass` on a pass's. A commit at or past the count takes it, and counts due don't stack: one profile takes
every multiple of 16 reached before it, one pass every count 8 past one. The stream whose commit is at the count
takes it before its next change; any stream that lands while it is still due takes it the same way.
`sh tools/ops/due.sh` says what is due on `origin/main` and since which count, read from its count and those trailers;
`tools/ops/commit.sh` runs it on the landed commit after a landing it waited out to 0.

The profile:
- **Record** three minutes of the running garrison with Java Flight Recorder, which attaches to the
  live JVM at about 1% cost: `sh tools/ops/profile.sh` (the recording under `GARRISON_RUNS/profiles/`).
- **Read** the self-time hot spots it prints: the samples counted by top frame, then each put to the
  project's own frame nearest the top - the JDK frame on top (a map lookup, a sort) is rarely where
  the fix goes. `profile.sh --read <file.jfr>` reads one already made, to compare against.
- **Fix** what dominates and has a cause in the code - a bad hash, a scan in a tick loop - not
  what's merely first. Measure again after, and put both sample counts in the commit message.
- A recording with almost no execution samples is a garrison doing nothing: check it's connected
  before reading anything into it.

## Refactor every sixteenth commit, between profiles

The operator's (2026-11-24): the code base is made easy to change - for whichever model is changing it - on a
schedule, as its speed is - tick and tock: a profile at every multiple of 16 commits, a refactor pass 8 past it. When
the commit count on main has reached 8 past a multiple of 16, the next commit is a refactor pass, before the next
change is started - due until taken, as the profile is ("Profile every sixteenth commit", above):
- **Measure** with `sh tools/ops/hotspots.sh`: the main sources by churn x size over the last 64 commits; the ones
  returned to in three of the last eight; the pairs that change together; the long lines; the slowest tests of the
  last verify. The lists are counts, not judgements - they say where a change costs most to make and to check.
- **Take the top of it, one extraction a pass**, with no change of behaviour: every test and simulation passes as it
  was, and nothing is fixed in the same commit. What to cut and along which lines is
  [backlog/split-oversized-sources.md](../backlog/split-oversized-sources.md) - by echelon, the way the processes
  will divide: a soldier's tick, a squad leader's state and orders, the platoon's missions, talking only in
  `command`'s value types.
- **Bring the caps down behind it** - `ArchitectureTest`: a file's lines (`OVER_THE_LIMIT`), `SoldierRunner`'s
  declarations (`RUNNER_FIELDS`), the long lines (`LONG_LINES`). They only shrink, and a build that adds to one fails:
  the control between passes.

Not only on the count. Three things call for the pass at the next commit, whatever the number:
- **A fix touched one decision in three places.** It has one home after.
- **Two measures of one fact disagreed** - what's counted and what's worked. One is derived from the other after.
- **A file is in "returned to" twice running**: the fixes there aren't holding.
- **A change had to be made in two places to stay consistent** (operator, 2026-11-24) - a constant, a predicate, a
  ladder over the same kinds: that is the fault, not the two edits. The fact has one home after and the rest read
  it; where the copies had drifted apart, which is right is decided and said, not averaged
  ([backlog/one-home.md](../backlog/one-home.md) lists the ones found).

**A pass re-reads what its code assumes** (operator, 2026-11-24). What a comment, a name or a constant takes for
granted was true when it was written: one camp, one mine, a level, a model deciding, work ending at dusk, a guard for a
case that can't arise now. Each one in the files a pass opens is checked against the code as it is. One that no
longer holds isn't put right in the pass - that changes an answer - but written into `backlog/` with the line that
states it and the line that contradicts it, and fixed as its own change; a guard whose case is gone is deleted the
same way, with the test that shows it gone.

A pass makes the next change cheaper to hold in mind: a decision as a pure function over value types with its unit
test, in a file of one job, is what a smaller model can own end to end; a decision threaded through a file of
eight thousand lines is not.

**The measure is whether a smaller model can make the change** (operator, 2026-11-24: the refactoring should make it
easier for lower-tier models to work in the code base). A pass is aimed at what stops one:
- **One decision, one file, one table.** To change an answer it reads the function, its table of evals and the rule's
  doc section - not the runner. Where a change needs a second file to stay consistent, that is the next extraction.
- **Inputs as values, said in the signature.** No field read from the middle of a tick, no order of calls to know: what
  a decision depends on is its arguments.
- **A fast answer to "did I break it".** A decision's own tests in seconds and the quick tier in a minute; a failure
  that says which rule broke and where its home is.
- **Nothing to know that isn't written where the work is.** A rule a change must keep is in `AGENTS.md`'s index or the
  doc it points at, not in a comment three files off.

It is checked, not supposed: after a pass, a small real change in the area it touched - a row flipped, a rule added -
is given to a smaller model with only the backlog item for a brief. Where it goes wrong is the next pass's target, and
is written into [backlog/split-oversized-sources.md](../backlog/split-oversized-sources.md).

## A comment is the rule and its reason

The operator's (2026-11-24): the history is in git. A comment says what the code must do and why, in the present
tense, and no more: not the run it was seen in, the soldier it happened to, or what was tried first. Those go in the
commit that made the change, briefly - what changed and why; the rest is the diff. A comment that needs an incident
to be believed wants a test instead, and names it. Comments that tell a story are cut down as their file is passed
through, and each refactor pass takes its file's.

## Standard formats go through standard libraries

XML, JSON, CSV and other standard formats are written and read with a library, never marshalled
by hand with a `StringBuilder` or string concatenation: hand-built output escapes nothing, so the
first `<` or `"` in a value breaks it silently. Prefer the JDK's own (`javax.xml.stream` for XML);
use a third-party library where the JDK has none (Jackson for JSON). The `<tags>` in the models'
prompts aren't one: they're labels in a template, not a document anything parses. Our own line-oriented resource files
(`block-classes-777.txt`) aren't a standard format and stay as they are.

## Names are imported

A class is imported at the top of the file and used by its simple name - never written out with its
package in the code. Imports go in three sorted groups: other packages, then `java.*`, then static
imports. Where two classes would share a simple name in one file, one of them gets a more
descriptive name rather than a qualified one.

## Docs

**`docs/` describes the system as it is; `backlog/` holds what will or might happen.** A doc
under `docs/` states only what the code does today. A sentence about what "will", "might" or
"should" happen is a backlog item, not documentation, and moves to `backlog/` (format:
[backlog/README.md](../backlog/README.md)). Landing a backlog item's work moves it to `landed`, or deletes it
when there is nothing to see in the field, and writes whatever stays true into `docs/` or the code in the same change;
a `landed` item is deleted when the field has shown it (backlog/README.md, "Lifecycle"). A reader never has to ask "is this built
yet?"

**What is known or decided lives in git; `C:/mc-state` holds only what runs** (operator, 2026-11-28). A design, a
plan, the operator's direction, a decision and its answer, a fault met live and left open, and work held back are
written into the repo: a design into its backlog item (a new item if there is none), held work as a local branch
`held/<name>` on the commit it was built on. None is kept only in a file under `C:/mc-state` or a scratchpad, where no
other session finds it. `C:/mc-state` holds the running system's state: the installed landing queue and its journal,
the deployed jar and its args, the registers' database, the logs and recordings, and the running records - the watch
log, the watch's goals, the agent ledger - until their new home is set (operator, 2026-11-28). A question for the
operator that a running record raises is written in its backlog item, and the record names the item. Only main is
pushed; a local branch is in git.

**Before every commit, check the docs against the code.** A targeted read of what the change
touched - `docs/`, README.md, DEVELOPMENT.md, AGENTS.md - for a prose claim it made untrue: a stale
example, a "doesn't do X yet" that now does. And the backlog: an item the change finished is
moved to `landed`, or deleted when the field has nothing to show, one it advanced is trimmed to what's left. A fact found in two places is collapsed to one
home, the other pointing at it.

**After every live run, review the tenets.** Each death, alert, timeout and order that was
awkward to give is checked against [docs/echelons/tenets.md](echelons/tenets.md): a soldier duty
that didn't hold, a squad leader's miss, or something no echelon's API could say. A gap becomes a
change to the tenets or the API, or a backlog item. Finding nothing to change is a fine outcome;
skipping the look isn't.

**Before starting a backlog item, sanity-check it.** It was written against the architecture and
requirements of its day, and both drift. Re-read it against the current code and docs:
- Does its "Why" still hold?
- Have its dependencies landed, or been made unnecessary?
- Does the design sketch still fit the module boundaries and the doctrine as they are now?

Before writing code, update or delete the item, or raise the mismatch with the user.

## Working without guidance

When a set of independent tasks all needs doing and nothing says which comes first, pick one and
keep going until all are done - don't stop to ask about the order. Work found along the way that
plainly needs doing is done too, not offered. Stop for a question only when the answer changes what
gets built, not when it; a question that doesn't block the work goes in the report at the end.
