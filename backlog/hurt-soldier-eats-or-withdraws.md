---
status: ready
priority: P1
---

# A hurt soldier eats over a held routine, and runs and hides from a fight it won't win soon

## Why
Eli (Bravo) died on field758 at about 10:47Z on 2026-12-01 to a skeleton arrow. He had been at 1.125 health and food
15 for four minutes, out of contact, with 61 bread in his pack:
- `Rations.wantsMeal` was true. But a meal starts only when the hands are free (`Hands.tick`), and Hands never
  preempts. ARMOURER held the hands at every status sample from 10:43 to his death.
- Armourer was walking to the workshop at (24,64,57) "for bread", logged every 2-5 s for ten minutes. It asked for
  bread with 61 in the pack because SoldierRunner bakes below `Subsistence.BASIC_LOAD` (64), and its 60 s give-up never
  fired because the walk's clock resets whenever `toStation` changes value. Earlier the walk to (36,64,59) gave up
  twice at 60 s and went back to the same stand: a retry that changed nothing.
- Three unseen hits at 10:42:35-56 took him from 4.125 to 1.125 while he held in withdrawal: the hostile he had
  withdrawn from was out of sight, so withdrawal answered RECOVER ("hold, out of contact it eats") under fire.
- His last answer was COVER_UNARMED against a skeleton 3.3 across and 5.6 below. He carried a stone sword and four
  armour pieces, but held an empty bow, which `Inventory.kit` reads as his weapon (a separate fault, below).

The rule, from the operator on 2026-12-01 ("yes when hurt, and the enemy will not die quickly, go run and hide at
50% health"):
- A hurt soldier's meal takes the hands from another routine.
- In contact with an enemy that won't die quickly, a soldier at or under 50% health withdraws: it runs and hides
  rather than holding.

## Done when
1. `HandsTest`: RATIONS calls for a meal while ARMOURER walks (and can stop). ARMOURER is told it isn't free, lets go,
   and RATIONS has the hands the next tick. Today ARMOURER keeps them.
2. `FoodSimulationTest.aHurtSoldierEatsOverAnArmourersWalk`: health 1.125, food 15, 20 bread and 27 wheat, an
   Armourer walk to a workshop above a pit. The soldier eats within about 5 s. Today there is no meal in 2 minutes.
3. Contact rows: a soldier at or under half health against a hostile it wouldn't kill before it could get clear of it
   answers HIDES. Eli's case is one, recorded as he was (an empty bow held, 4 armour, health 1.125, a skeleton 3.26
   across and 5.58 below) and as first described (no weapon, no armour, a skeleton 1 across and 4 up, under fire).
   Today's answer is COVER_UNARMED. A withdrawal hit while holding out of sight hides again (today RECOVER).
4. Armourer doesn't bake with a pack at or above the resupply level (61 bread, 35 wheat: no bake), and its give-up
   fires after 60 s of walking with the station no nearer, however often the walk is let go or its stand changes; a
   stand given up on is not the next one tried.

## Notes
The design (designer, 2026-12-01). Time-to-kill and escape figures are worked by hand from `Engagement`'s formulas;
the rows confirm them.

### Definitions, from what the soldier knows
- **Hurt, for the meal:** health below `Condition.MAX_HEALTH` with food in the pack - what `Rations.tick` already
  reads. The meal is `Rations.wantsMeal`'s (food <= 15, or hurt and food < 18). No new threshold.
- **Hurt, for withdrawal:** health known and <= `ContactThresholds.HURT_HEALTH = Condition.MAX_HEALTH / 2` (10, "at
  50%"), read by a new `ContactThresholds.hurt(h)` (`h >= 0 && h <= HURT_HEALTH`). The QUIET_ARCHER and PAST_ARCHER
  guards in `Contact` read the same constant.
- **An enemy that won't die quickly:** the soldier's time to kill it (`Engagement.timeToKill`: walk into reach, then
  blows at its weapon's damage and rate against the hostile's health) exceeds its time to get clear
  (`Engagement.escapeSeconds`, extracted from `escape` before it multiplies by the damage rate: clear of a melee hostile
  is reach + 4, of an archer range + 5 with the archer following at 2.2). The hostile's damage rate is the same both
  ways, so this is the shorter exposure. Can't get clear (boxed in, pace 0; a zombie that keeps up with a walk; a swim
  from an archer) is infinite, and today's rules hold: a forced fight, or the near ambush.
- **Untracked attackers:** damage taken with nothing tracked in contact counts as under fire, as today
  (`underFireTicks`); inside a withdrawal it hides (`Withdrawal.HIDE`, below).
- **Eli:** as recorded, unarmed kill 0.8 s walk + 20 fists at 4/s = 5.8 s against a sprint escape of
  (15+5-6.46)/(5.6-2.2) = 4.0 s: HIDES. As first described: 5.26 s against 4.67 s: HIDES. Boxed in the pit (pace 0):
  the near ambush, as today. At 1.125 every answer is near death; the meal four minutes earlier is what saves him.

### Hands: a call and a yield, two-phase
- `Hands.Turn` gains `default boolean calls()` (wants the hands over a routine under way ranked below it) and
  `default boolean yields()` (under way, it can stop at its own guard now).
- Pure: `record Hands.Claim(boolean active, boolean calls, boolean yields)` and
  `static boolean Hands.free(Routine r, Map<Routine, Claim> claims)`. A routine under way is not free when one ranked
  above it calls, or is under way, and this one yields; otherwise any routine is free while no other is under way
  (today's rule); of several under way at once, the highest-ranked is free if every other yields. `Hands.tick` builds
  the claims in its loop as it reads `active()` today.
- The preempted routine sees `tick(false)`, the path it already has for "not free", and plans again once free; the
  caller takes the hands the next tick, so two routines never act on one tick.
- Who calls: RATIONS only. Pure `Rations.calls(food, hurt, hasFood, safe)` = `safe && hasFood && wantsMeal(food,
  hurt)`, `safe` = `(!threatened || eatsInCover) && !creeperNear`; the instance adds `script == null && cooldown == 0`,
  so a failed meal's cooldown can't keep a routine let go with no meal. `foodCalls`' meal half in SoldierRunner reads
  `rations.calls(...)` - one home for "a meal calls".
- Who yields: ARMOURER only in this change: `Armourer.yields()` = `!crafter.active() && !fitter.active()` (walking or
  digging, never a window open or fixtures half-placed). Every other routine keeps `false`.
- Shell: a `Slots.turn(active, calls, yields, tick)` overload; the RATIONS and ARMOURER turns in SoldierRunner wire
  them. All on the soldier's tick thread; no new runner fields.

HandsTest rows:

| Under way | Calls | Yields | New | Today |
|---|---|---|---|---|
| ARMOURER | RATIONS | yes | tick 1 both told false; tick 2 RATIONS has the hands | ARMOURER keeps them |
| ARMOURER, window open | RATIONS | no | ARMOURER keeps them | same |
| HANDOVER | RATIONS | no | HANDOVER keeps them | same |
| SUPPLY_RUN (above) | RATIONS | - | SUPPLY_RUN keeps them | same |
| ARMOURER | nobody | yes | ARMOURER free | same |
| ARMOURER | SCAVENGER (below) | yes | ARMOURER free | same |
| RATIONS and ARMOURER both under way | - | ARMOURER yes | RATIONS free, ARMOURER not | both not free |
| ARMOURER and FORESTER | RATIONS | both yes | both told false | both keep them |

RationsTest rows for `calls` (hurt = health < 20): food 15 hurt: yes (Eli); 17 hurt: yes; 18 hurt: no; 16 unhurt: no;
15 unhurt: per Question 1; no food in pack, threatened out of cover, creeper within 8, or in the cooldown after a
failed meal: no.

### Engagement: HIDES at half or under
- Pure, in `Engagement`: `hides(soldier, hostile, clear)` = `ContactThresholds.hurt(health) &&
  isFinite(escapeSeconds) && timeToKill > escapeSeconds`, with `archerHides` and `meleeHides` wrappers mirroring
  `archer()` and `melee()`.
- `Contact.Response.HIDES` ("runs and hides: at half its health or under, a fight it won't finish before it could get
  clear"), decided after the existing exchange so it overrides only answers that held or fought:
  - melee: exchange not ENGAGE -> GETS_CLEAR; `meleeHides` -> HIDES; else FIGHTS / FIGHTS_BARE.
  - archer: unarmed -> HIDES if `archerHides`, else COVER_UNARMED; lost exchange -> COVER_EXCHANGE_LOST; `archerHides`
    -> HIDES; then COVER_BELOW, COVER_NO_ROUTE, FIGHTS as today.
  - Creepers, the enderman's BACKS_OFF, let-be answers, SHOOTS, the near ambush and OFF_THE_LIP stay ahead of it.
- The move (DeterministicSoldier): HIDES from an archer takes the cover branch (`coverFrom` at a sprint, else straight
  away); from a melee hostile, the GETS_CLEAR move. Both hold through `withdrawFrom(..., hides = true)` whatever the
  weapon, so it stays withdrawn until healed past `max(Engagement.line(...), ContactThresholds.PAST_HURT)`,
  `PAST_HURT = HURT_HEALTH + 1` - ending at the line itself would hide again the next tick.
- Inside a withdrawal begun by HIDES, "boxed in" is "escape infinite", not `exchange == ENGAGE` (which says fight
  whenever getting away costs more than the health left, and would undo the hide at once): one field,
  `withdrawHides`.
- `Engagement.withdrawal(...)` gains `underFire`: RECOVER only when not under fire; under fire with the hostile it
  withdrew from gone or >= 20 off, the new `Withdrawal.HIDE`. Its threat is pure `Contact.hideFrom(near, at, arrows)`:
  the first of `Contact.inOrder` over every tracked hostile, seen or not, else the nearest arrow; it makes the
  BREAK_CONTACT move from it ("withdraws: hides under fire, from <kind> <off>"). With nothing known it holds, and the
  "hurt unseen" note says so.
- Hurt and stalled (Question 8): at half or under, a second with no headway toward cover counts as boxed in, handing
  it to the near ambush or OFF_THE_LIP without waiting for a hit that may be the last.

EngagementTest `hides` rows:

| Kit | Armour | Health | Hostile, off | Pace | Hides |
|---|---|---|---|---|---|
| bare | 0 | 8 | zombie 2 | sprint | yes (5 s against 2.5) |
| stone sword | 0 | 8 | zombie 2 | sprint | no (2.5 = 2.5, a tie) |
| wooden sword | 0 | 8 | zombie 2 | sprint | yes (3.1 against 2.5) |
| stone sword | 0 | 8 | zombie 2 | walk | no (a zombie keeps pace) |
| stone sword | 0 | 8 | zombie 2 | boxed | no |
| stone sword | 0 | 10 | zombie 6 | sprint | yes (half counts) |
| stone sword | 0 | 11 | zombie 6 | sprint | no |
| stone sword | 0 | -1 | zombie 2 | sprint | no (health unknown) |
| empty bow | 4 | 1.125 | skeleton 6.46 | sprint | yes (Eli: 5.8 against 4.0) |
| stone sword | 0 | 8 | skeleton 7 | sprint | no (3.4 against 3.8) |
| stone sword | 0 | 6 | skeleton 12 | sprint | yes (4.6 against 2.4) |
| stone sword | 0 | 6 | skeleton 12 | swim | no |
| stone sword + empty bow | 3 | 4 | skeleton 7.4, stalled | sprint | yes |

Withdrawal rows: under fire, unseen, follows or holds ground, 25 off or gone: HIDE (today RECOVER); not under fire:
RECOVER; in sight at 5: BREAK_CONTACT; healed or nothing to heal on: RESUME. `hideFrom`: zombie 5.7 and skeletons 15.5
unseen -> the skeleton; zombie only -> the zombie; an arrow only -> the arrow; nothing -> empty.

ContactEvalTest rows that flip, each a stated change (confirm by running): bare at 4 with a zombie on it, FIGHTS_BARE
-> HIDES (Question 4); bare, 4 armour, at 10, zombie at hand, FIGHTS_BARE -> HIDES; stone sword, 4 armour, at 6, zombie
6 off, FIGHTS -> HIDES; shield up, stone sword, at 6, skeleton 12, FIGHTS -> HIDES (Question 4); skeleton across a
ravine not shooting at 10, PAST_ARCHER -> HIDES (Question 6); at 9.9, COVER_NO_ROUTE -> HIDES; Alice's quiet archer at
4, COVER_NO_ROUTE -> HIDES; `everyHostile` bare at 4, 6 off, COVER_UNARMED -> HIDES for the four archer kinds. Stone
sword ties (zombie at hand at 8 and 6, enderman at 6) stay FIGHTS.

### Armourer
- Bakes only below `Subsistence.RESUPPLY` (32): SoldierRunner's `carriedRations < Subsistence.BASIC_LOAD` becomes
  `Subsistence.low(carriedRations)` (Question 7). A baker by duty order keeps baking its batch.
- New pure `bot.supply.StationWalk(BlockPos stand, double nearest, int walked, int gone)` with
  `next(was, standOrNull, off, paused)` and `overdue()` (walked > 1200 ticks, 60 s), replacing Armourer's `errandTo`,
  `errandNearest`, `errandFrom`, `errandGone`. The clock counts ticks walked without getting 2 blocks nearer, only while
  a stand is set and not paused by a threat; only progress (2 blocks nearer, arriving, a thing made) resets it. A
  changed stand re-bases `nearest` and keeps `walked`; a let-go keeps it for up to 1200 ticks.
- A retry changes something: a `Setbacks<BlockPos> stands`. Overdue gives up and bars the stand; `walkToStation` and
  `fitOut` skip barred stands for another station or workshop; none left, the give-up is said; three in a row, and
  `failure()` says it can't (the existing CANTCO and duty-book paths). Arriving clears it.
- StationWalkTest rows: a new walk; 2.1 nearer resets; no nearer +1; let go 99 or 150 ticks keeps it (today 150 is a
  new errand); let go 1201 forgets; stand switched keeps it (today resets); paused unchanged; overdue at 1201; Eli's
  stand re-set every 40-100 ticks, 9-15 off for ten minutes: overdue at 60 s walked. ArmourerTest
  `aWalkReSetEveryFewSecondsIsGivenUpAndNotRetriedAtTheSameStand` (today no failure in 10 minutes). A sim
  `aSoldierWithAFullPackDoesntBakeTheWheatItCarries` (61 bread, 35 wheat, 2 min: unchanged; today it bakes).

### Commits
Rows first, with today's answers (a known-failure mark on a sim), then the fix that flips them.

| # | Commit | Size | Risk |
|---|---|---|---|
| 1 | Room: SimServer is at 1000/1000; extract one cohesive piece (e.g. crop growth) into a `Sim*` class. No behaviour change. | +-50 | low |
| 2 | The sim eats: `useItem` on held FOOD takes one, food +5 capped at 20, a health update; `condition(name, health, food)`. Today a sim meal throws `UnsupportedOperationException`, which `Script` doesn't catch. Name every sim assertion it changes (`FoodSimulationTest:409`, Hal eats the bread he's handed). | +30 test | medium |
| 3 | Rows 1-2 at today's answers: `Turn.calls/yields` defaults, `Hands.Claim` and `free()` encoding today's rule, `Rations.calls`, HandsTest and RationsTest rows, the FoodSimulationTest sim as a known failure. | +150 | none |
| 4 | Fix rows 1-2: `Hands.tick` uses `free()`; `Armourer.yields`; the `Slots.turn` overload; runner wiring; `foodCalls` reads `rations.calls`. Docs. | +70/-15 | medium |
| 5 | Row 4 at today's answers: StationWalk and its test, the ArmourerTest row, the full-pack bake sim as a known failure. | +120 | none |
| 6 | Fix row 4: StationWalk in Armourer, the `stands` setbacks, the runner's bake below `low`. Docs. | +90/-35 | medium-low |
| 7 | Rows for row 3: `escapeSeconds` extraction (no change), `ContactThresholds.hurt`, `HURT_HEALTH = MAX/2`, Eli's ContactEvalTest rows at COVER_UNARMED, the withdrawal row at RECOVER. | +50 | none |
| 8 | Fix row 3: `hides`, HIDES, `withdrawal(+underFire)` and HIDE, `hideFrom`, DeterministicSoldier's dispatch, line, boxed-in check and HIDE branch; the flipped rows; `RecordedContactTest.eliHidesFromTheSkeletonsInHisPit` on `worlds/contact-eli-field758.json` (from `garrison-state/worlds/Eli-1796122021668.json`, Eli at 4.125 with the skeletons as at 10:42:35). Docs. | +130/-20, +60 test | high |
| 9 | Hurt and stalled counts as boxed in (Question 8), with a CombatScenarioTest row: at 1 health in a pit, an archer 3 off, assaults within a second. | +3, +30 test | medium |

- DeterministicSoldier is at 950 and lands about 975; if another stream fills it first, extract `withdraw` and
  `withdrawFrom` with their fields. Contact, Engagement, Hands, Rations and Armourer stay well under 1000.
- `lava-is-a-drop` changes `Body.overDrop`, which the hide's `stepGuarded`, `evade` and `coverFrom` read; this change
  doesn't edit `Body`. `night-stair-lights` touches SoldierRunner's night steps, away from these edits.
- Each test commit regenerates docs/test-map.md. Nothing survives a restart: the walk clock, the stand bars and the
  meal cooldown are per-routine tick state.

### Docs to change
- docs/architecture.md (Hands): a routine ranked above may call for the hands (a wanted meal, `Rations.calls`); one
  under way below it that can stop now (`Turn.yields`) is told it isn't free, lets go at its own guard and plans again;
  the caller takes the hands the next tick; one that can't stop keeps them.
- docs/echelons/soldier/routines.md: "Nothing preempts" becomes "only a meal preempts, and only a routine that says it
  can stop"; the ARMOURER row gains the meal and the walk's give-up.
- docs/military-doctrine.md: the meal takes the hands from a routine that can stop; bakes below 32.
- docs/echelons/soldier/capabilities.md, Fighting: at half or under, a hostile it wouldn't kill before it could be
  clear is run from and hidden from (`Contact.HIDES`, operator 2026-12-01), held out of sight until healed past half;
  hit where it holds, it hides again.
- backlog/engagement-rules.md: the HIDES row, BUILT; the line is now the operator's half.

### Follow-ups, each its own item when this lands
- Move the eight `foodCalls` routines onto `yields()` and delete `foodCalls`' meal half.
- A held empty bow counts as no melee weapon with a sword on the hotbar (`Inventory.kit`): Eli fought as unarmed.
- Meals interrupted every 5 s ("'eat' interrupted - no longer free to stop", field758 10:11-10:16).

## Questions
1. Which meal takes the hands: any meal the soldier wants (food <= 15, or hurt and below 18), or only a hurt
   soldier's? Recommend any wanted meal: `foodCalls` already pulls eight routines off for any meal, so it is one rule.
   `returns-to: build`
   answer:
2. Which routines can be preempted now: ARMOURER only, the others moved onto `yields()` in a follow-up, or all now?
   Recommend ARMOURER now; each routine's let-go needs its own check. `returns-to: build`
   answer:
3. "Won't die quickly": time to kill longer than time to get clear, or a fixed number of seconds? Recommend time to
   kill against time to get clear: the same damage rate both ways makes it the shorter exposure, no new constant, and
   "can't get away means fight" stays. `returns-to: build`
   answer:
4. At half or under, when neither fight nor flight is survivable by the reckoning: run when the run is shorter, or
   keep today's "can't get clear alive: fight"? Recommend run when shorter: the reckoning assumes the whole run in the
   open, and cover cuts it short. It flips "bare hands at 4, zombie on it" and "shield up, skeleton 12 off" to HIDES.
   `returns-to: build`
   answer:
5. A soldier with a bow and arrows at half or under: shoot as today, or hide? Recommend shoot for now: there is no bow
   kill-time model yet (engagement-rules). `returns-to: build`
   answer:
6. Exactly 10 health counts as hurt ("at 50%")? Recommend yes; it flips the not-shooting skeleton across a ravine from
   PAST_ARCHER to HIDES. `returns-to: build`
   answer:
7. A soldier bakes its wheat below 32 rations (Subsistence's resupply level) or below 64 (its basic load, as
   docs/military-doctrine.md says)? Recommend below 32: baking is a walk, and wheat above that goes to the stockpile's
   bakers. With 64, Eli at 61 still bakes. `returns-to: build`
   answer:
8. At half or under, a second stalled short of cover counts as boxed in (so it fights the near archer) without waiting
   for a hit? Recommend yes, as its own commit: at 1 health the hit that proves it is the last. `returns-to: build`
   answer:
9. Eli's row recorded with his real kit (an empty bow held, 4 armour) beside the item's first description, and the
   held-bow fault traced as its own item? Recommend yes. `returns-to: build`
   answer:

## History
- 2026-12-01 proposed from the operator's answer to a dig-session question.
- 2026-12-01 designed (designer); the item made ready with nine questions for the operator.
