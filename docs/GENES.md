# Genes

Milestone 3 (Genetics) introduces the gene registry, starting with six genes; Milestone 5 added
two more (`optimalTemperature`, `temperatureTolerance`); Milestone 6 added seven predation genes
(`dietPosition`, `mouthSize`, `jawStrength`, `armor`, `spines`, `toxicity`,
`preyColorPreference`); Milestone 7 added three reproduction genes (`sexualReproductionTendency`,
`matePreferenceHue`, `matePreferenceStrength`). All are registered in
`com.fishsim.sim.genetics.GeneRegistry.STANDARD`
(`sim/src/main/java/com/fishsim/sim/genetics/GeneRegistry.java`), in the order below — that
registration order is a gene's index into every `Genome`'s value array (SPEC.md §5.1). The
registry now has 18 genes total.

Genomes are haploid. Reproduction is per-event asexual (clone + mutation) or sexual (find a
mate, blended crossover + mutation, SPEC.md §4.7), chosen by each fish's own
`sexualReproductionTendency` gene — see "What Milestone 7 added" below.

**"Predators are not a separate class" (SPEC.md §4.8).** Every fish carries all of the genes
below, predation ones included. `dietPosition` near 0 makes the rest mostly moot in practice (a
fish below `fish.minCarnivoryToHunt` never attempts an attack), but nothing stops a mutation from
drifting any fish toward carnivory — there's no hardcoded predator/prey split anywhere.

As of Milestone 4, `bodyLength` and `metabolismRate` each carry both a cost *and* a benefit, so
selection has a real tradeoff to weigh rather than a one-directional pressure toward a gene's
minimum. See "What Milestone 4 changed" below for what those benefits are and what running actual
selection against them showed.

| Gene | Category | Range | Default | Effect | Cost / tradeoff |
|---|---|---|---|---|---|
| `bodyLength` | morphology | `[0.4, 2.5]` | `1.0` | Doubles as body mass, which drives basal metabolism (`mass^0.75`), movement cost (`speed² × mass`), and — since Milestone 4 — the per-tick eating-rate ceiling (`eatRate × mass^0.75`). Also scales draw size in `core`'s `FishRenderer`. | Strictly higher basal and movement cost. Offset by a higher eating-rate ceiling — see below for which one wins and why. |
| `bodyHue` | morphology | `[0, 1]` | `0.55` | Hue fraction used for procedural rendering color (SPEC.md §7.1). Since Milestone 6, contrast against the local biome's `backgroundHue` affects how easily a predator's `detectionChance` notices this fish (camouflage, SPEC.md §4.8). | Blending in helps survival, but there's no single safest hue since biomes differ, and predators' `preyColorPreference` can drift to expect whatever hue is locally common anyway — see the aposematism note below. |
| `metabolismRate` | physiology | `[0.003, 0.03]` | `0.01` | Basal metabolism per tick = `metabolismRate × mass^0.75` (Kleiber's law, SPEC.md §4.1). Since Milestone 4, also scales max speed/acceleration relative to the registry default (SPEC.md §5.3: "faster energy use, faster ... movement"). | Directly costs energy every tick. Offset by faster swimming — see below. |
| `optimalTemperature` | physiology | `[0, 30]` | `15` | Preferred temperature (SPEC.md §4.9/§5.3); the environment's actual temperature comes from a fish's biome and depth (`Environment.temperatureAt`, Milestone 5). | A penalty (`temperaturePenaltyCoefficient × deviation²`) grows once the local temperature is farther than `temperatureTolerance` from this value. No single value is optimal everywhere the world's gradient and biomes cover, so this creates real spatial selection pressure instead of converging on one value. |
| `temperatureTolerance` | physiology | `[1, 15]` | `5` | Half-width of the penalty-free zone around `optimalTemperature`. | A small constant metabolic tax scaled by this gene (`temperatureToleranceCostCoefficient × tolerance`), charged every tick even exactly at the optimum — otherwise wider tolerance would be a free upgrade and just max out. |
| `clutchSize` | reproduction | `[1, 6]` | `2` | Offspring produced per reproduction event (rounded to nearest integer). | More offspring means less energy invested in each one — the parent pays `clutchSize × eggEnergy` total. |
| `eggEnergy` | reproduction | `[1, 10]` | `4` | Energy given to each offspring at birth, paid by the parent. | Higher means stronger offspring but fewer fit in one reproduction event's energy budget. |
| `reproductionEnergyThreshold` | reproduction | `[5, 50]` | `15` | Minimum energy a fish must have stored before it reproduces. | Low means breeding often but risking the parent's own survival; high means waiting for a surplus that may never come. |
| `dietPosition` | diet | `[0, 1]` | `0.15` | 0 = herbivore, 1 = carnivore. Splits `digestionEfficiency` between plant and meat (`plantEff = digestionEfficiency*(1-diet)`, `meatEff = digestionEfficiency*diet`) and gates hunting (must exceed `fish.minCarnivoryToHunt`). | "Generalists are mediocre at both" (SPEC.md §4.8) — a mid-range value gets partial efficiency on each food source rather than full efficiency on either. |
| `mouthSize` | diet | `[0.2, 1.5]` | `0.5` | Max prey mass this fish can attack, as a ratio of its own mass (`preyMass <= mouthSize * attackerMass`, SPEC.md §4.8). | No direct energy cost. The cost is opportunity: sized for big prey that either doesn't exist locally or that `dietPosition`/`jawStrength` aren't equipped to actually catch — and it does nothing for plant-eating. |
| `jawStrength` | diet | `[0, 1]` | `0.2` | Raises catch probability against armored/spined prey (SPEC.md §4.8). | Small constant energy tax every tick (`jawStrengthUpkeepCoefficient`), whether or not this fish hunts that tick — a crushing bite is metabolically expensive tissue to maintain. |
| `armor` | morphology | `[0, 1]` | `0.05` | Reduces a predator's catch probability against this fish (SPEC.md §4.8). | Counted as extra *effective* mass in the movement-cost formula only (`armorMassPenaltyCoefficient`) — heavier to move, but doesn't add to actual body mass, basal metabolism, or eating rate. A pure mobility tax. |
| `spines` | morphology | `[0, 1]` | `0.05` | Also reduces catch probability (SPEC.md §4.8: "can injure or deter"), independent of armor. | Small constant energy tax every tick (`spinesUpkeepCoefficient`), same reasoning as `jawStrength`. |
| `toxicity` | physiology | `[0, 1]` | `0.05` | Damages an attacker that successfully catches and eats this fish, proportional to this value (`toxicityDamageCoefficient`, SPEC.md §4.8). | Significant constant energy tax every tick (`toxicityUpkeepCoefficient`, SPEC.md §5.3: "significant energy cost") — producing/storing toxin isn't free just because it hasn't been used. |
| `preyColorPreference` | diet | `[0, 1]` | `0.55` | Hue this fish's hunting "search image" is tuned to; prey with a close `bodyHue` are more likely to be noticed, on top of camouflage contrast (SPEC.md §4.8, user-requested). | Mirrors `matePreferenceHue`'s cost pattern (SPEC.md §5.3): tuning to one hue means missing prey of other hues, not a free detection upgrade. |
| `sexualReproductionTendency` | reproduction | `[0, 1]` | `0.5` | Per-reproduction-event probability (SPEC.md §4.7) of attempting sexual reproduction (find a compatible, willing, preferred mate; blended crossover; then mutate) instead of asexual (clone self; then mutate). | Asexual always succeeds. Sexual can fail outright — no mate found in range this tick means the whole reproduction attempt is skipped, no fallback — so leaning sexual costs real missed reproduction opportunities whenever mates are scarce (SPEC.md §5.3: "asexual = fast, less variation"). |
| `matePreferenceHue` | reproduction | `[0, 1]` | `0.55` | The `bodyHue` this fish's mate search is tuned to prefer (assortative mating, SPEC.md §4.7: "critical for sympatric speciation"). | Combined with `matePreferenceStrength`, narrows the pool of acceptable mates — see below. |
| `matePreferenceStrength` | reproduction | `[0, 1]` | `0.3` | How strictly `matePreferenceHue` is enforced: interpolates the acceptable hue window between `fish.matingHueToleranceMax` (loose) and `fish.matingHueToleranceMin` (strict). | A pickier fish (higher strength) rejects more otherwise-willing, otherwise-compatible candidates, so it reproduces sexually less often — pickiness is a real cost, not a free filter. |
| `schoolingCohesion` | behavior | `[0, 1]` | `0` | Pull toward the centroid of nearby same-species neighbors (SPEC.md §4.6 Stage 1: "school"). Defaults to 0 — schooling has to be worth evolving, not assumed, same pattern as `dietPosition`/`toxicity`/`armor`/`spines`. | "Competition for food within the school" (SPEC.md §5.3) — an emergent cost from the existing food economy (tighter clusters draw on the same local algae cells), not a bolted-on tax. |
| `schoolingAlignment` | behavior | `[0, 1]` | `0` | Steer toward the average heading of nearby same-species neighbors (SPEC.md §4.6 Stage 1). | "Less individual flexibility" (SPEC.md §5.3) — matching the group's heading pulls a fish away from where its own wander/seek-food forces would otherwise take it. |
| `maturityAge` | reproduction | `[0, 3000]` | `0` | Minimum age (ticks) before this fish can reproduce at all (SPEC.md §5.3: "when reproduction starts"), checked before `reproductionEnergyThreshold`. Defaults to 0 (no minimum), matching the population's behavior before this gene existed. | A low value pays a small *permanent* metabolic tax for the fish's whole life (`maturityAgeCostCoefficient / (maturityAge + maturityAgeCostFloor)`) — see below for why the cost is modeled directly rather than left emergent. A high value risks dying of anything else before ever getting a single chance to reproduce. |
| `visionRange` | senses | `[0.4, 2.5]` | `1.0` | Multiplier on how far this fish can see food cells while foraging in STEERING/HYBRID mode (scales `config.senseRadius`'s cell search, SPEC.md §5.3: "detect things farther away"). Defaults to `1.0` (neutral) — reproduces the exact fixed sense radius every fish already had before this gene existed. | Only the portion ABOVE the neutral default of `1.0` is taxed (`visionRangeCostCoefficient × max(0, visionRange - 1.0)`, SPEC.md §5.3: "energy cost") — staying at or below the default costs nothing extra; only reaching farther does. |
| `fleeDistance` | behavior | `[0, 150]` | `0` | How far away this fish notices a threat (a fish whose `mouthSize × mass` could eat it) and steers directly away from it, in STEERING/HYBRID mode (SPEC.md §5.3). Defaults to `0` (never flees) — the first Behavior gene to give STEERING mode any predator-avoidance at all; previously only the NEURAL brain's threat input could learn to react to danger. | "Too early wastes feeding time" (SPEC.md §5.3) — fleeing and seeking food are mutually exclusive within a tick, so a larger `fleeDistance` means giving up more feeding opportunities to threats that were often never actually going to catch this fish. Emergent from the existing food economy, not a bolted-on tax. |
| `aggression` | behavior | `[0, 1]` | `0.7` | Per-tick probability that a hunting-capable fish actually commits to an attack attempt (SPEC.md §5.3: "likelihood to attack/chase"), checked in `FishSystem.predate()` before `attemptAttack()` — an additional filter on top of the brain's own gate in NEURAL/HYBRID mode, not a replacement for it. | "Energy spent, injury risk" (SPEC.md §5.3) — `attackAttemptEnergyCost` is charged the moment a predator commits to a lunge (win or lose), plus `failedAttackInjuryCost` specifically when the prey escapes. A more aggressive fish pays both more often. |
| `fatStorageCapacity` | physiology | `[0.5, 2]` | `1.0` | Multiplier on `fish.baseFatStorageCapacity`; a fish's energy is clamped to this cap every tick and on a successful kill (SPEC.md §5.3: "survives famine"). Defaults to `1.0` — the cap (`baseFatStorageCapacity`, set far above anything a default population accumulates) is a no-op at the default, the same shape `visionRange` uses. | Only the portion ABOVE the neutral default of `1.0` is taxed (`fatStorageCostCoefficient × max(0, fatStorageCapacity - 1.0)`, SPEC.md §5.3: "heavier, slower") — a bigger-than-baseline reserve costs upkeep even when it isn't full. |
| `preySizePreference` | diet | `[0, 1]` | `0.5` | Preferred prey mass as a fraction of this predator's own `maxPreyMass` ceiling (SPEC.md §5.3: "target small vs large prey") — feeds `detectionChance` the same way `preyColorPreference` already does, but on relative size instead of hue. Defaults to `0.5` (no particular bias), the same kind of genuine mid-range default `preyColorPreference`/`matePreferenceHue` use. | "Specialization" (SPEC.md §5.3) — mirrors `preyColorPreference`'s cost exactly: tuning toward one size means missing prey of other sizes, not a free upgrade to notice everything equally well. |
| `preferredDepth` | behavior | `[0, 1]` | `0.5` | Where this fish tends to stay, as a fraction of `worldHeight` (SPEC.md §4.9: `y=0` shallow, `y=worldHeight` deep). Steers toward it with a constant-magnitude pull (`preferredDepthWeight`, STEERING/HYBRID), alongside wander/seek-food/schooling. Defaults to `0.5` (mid-water), a genuine value like `preySizePreference`. | "Environment-dependent" (SPEC.md §5.3) — not a direct tax: a fixed depth preference is only as good as that depth's local temperature/food relative to this fish's own genes, an emergent opportunity cost from the existing environment gradient. |
| `territoriality` | behavior | `[0, 1]` | `0` | Extra repulsion against same-species neighbors within the existing `separationRadius` query (SPEC.md §5.3: "defends a home area" — read here as defending immediate personal space, not a remembered birth location). Defaults to `0` (no extra push beyond ordinary separation), the same "hasn't evolved this yet" pattern `schoolingCohesion`/`fleeDistance` use. | "Fights cost energy" (SPEC.md §5.3) — `territorialFightEnergyCost` is charged once per tick a same-species neighbor actually triggers the extra push; no intruder, no cost. |
| `huntingStyle` | behavior | `[0, 1]` | `0` | Ambush (0) vs. pursuit (1) — a hunting-capable fish steers toward the nearest catchable candidate within `huntRadius` instead of only waiting for one to wander into range (SPEC.md §5.3). `attemptAttack`'s detection/catch rolls are unaffected. Defaults to `0` (pure ambush, the predation behavior every fish already had), the same zero-regression pattern `fleeDistance` uses. | "Ambush needs camouflage; pursuit needs speed" (SPEC.md §5.3) — not a direct tax: closing distance means covering ground, so it costs the same `movementCost` (speed² × mass) every fish already pays for moving at all. |
| `activityCycle` | behavior | `[0, 1]` | `1.0` | Preferred light level — 0 nocturnal, 1 diurnal (SPEC.md §5.3, needs a day/night cycle: see `EventsConfig.dayNightEnabled`, Milestone 21). Compared each tick against `Environment.lightAt`. Defaults to `1.0`, exactly matching this sim's surface light with no day/night cycle active — the same "default matches the unmodified baseline" property `optimalTemperature` already has. | `activityCycleCostCoefficient × \|lightAt01 - activityCycle\|` (SPEC.md §5.3: "matches or mismatches sense genes") — grows with depth even at the default (light dims with depth like temperature drops), and further with an active day/night mismatch. |
| `parentalCare` | behavior | `[0, 1]` | `0` | How much a parent invests in its brood at the reproduction event (SPEC.md §5.3: "guards eggs, raising survival") — each offspring gets `parentalCareEnergyBonusPerOffspring × parentalCare` extra starting energy on top of `eggEnergy`. Modeled at the reproduction event, not as an ongoing guarding state (see "What Milestone 22 added"). Defaults to `0` (no bonus, today's behavior unchanged). | "Parent can't feed while guarding" (SPEC.md §5.3) — a one-time `parentalCareGuardingCost × parentalCare` paid by the parent per reproduction event, on top of the ordinary `clutchSize × eggEnergy` cost. |
| `colorDiscrimination` | senses | `[0.5, 2]` | `1.0` | Multiplier on a predator's own sensitivity to `detectionChance`'s camouflage-contrast term only (SPEC.md §5.3: "see through camouflage") — the `preyColorPreference`/`preySizePreference` terms in that same formula are untouched. Defaults to `1.0` (neutral, reproduces today's contrast weighting exactly), the same shape `visionRange` uses. Only the predator-detection half of "see through camouflage, judge mate colors" is implemented. | Only the portion ABOVE the neutral default of `1.0` is taxed (`colorDiscriminationCostCoefficient × max(0, colorDiscrimination - 1.0)`, SPEC.md §5.3: "energy cost") — staying at or below the default costs nothing extra. |
| `lateralLineSensitivity` | senses | `[0, 1]` | `0` | Extends the `fleeDistance` gene's own detection radius by `lateralLineRadiusBonus × this gene` (SPEC.md §5.3: "detect nearby movement in any light" — nothing about the bonus depends on `Environment.lightAt`). Only extends an already-evolved flee radius; has no effect while `fleeDistance` is at its own default of `0`. Defaults to `0`, so the two zero defaults compound to no effect, matching every other zero-default Behavior/Senses gene this session. | `lateralLineUpkeepCoefficient × this gene` (SPEC.md §5.3: "energy cost") — a constant per-tick tax, the same upkeep-regardless-of-use pattern `jawStrength`/`spines`/`toxicity` already use. |
| `fieldOfView` | senses | `[0, 1]` | `1.0` | Fraction of a full circle a fish's `fleeDistance` threat-detection cone covers (SPEC.md §5.3: "wider awareness"), centered on its current heading (velocity direction, falling back to `wanderAngle` near-stationary). Only narrows `nearestThreat`'s candidates, not `nearestPrey`/`huntingStyle`'s. Defaults to `1.0` — a half-angle of exactly π, which can never exceed any angle difference, so the angular filter is a structural no-op at the default. | "Lower acuity/range at the edges" (SPEC.md §5.3) — not an energy tax: a narrower cone gets a detection-*range* bonus instead (`effectiveRadius × (1 + fieldOfViewAcuityBonus × (1 - fieldOfView))`), so wide awareness and long acuity are a genuine two-sided tradeoff, not both free. |
| `growthRate` | physiology | `[0.5, 2]` | `1.0` | Speed multiplier on how quickly a fish finishes a fading "youth tax" derived from its own `age` (SPEC.md §5.3: "reach adult size faster") — not a literal size-over-time change (`bodyLength`/mass stay fixed at birth, a known simplification). Entirely opt-in: `fish.growthDurationTicks` defaults to `0`, making the whole mechanic a structural no-op. | "Higher energy demand while young" (SPEC.md §5.3) — `growthCostCoefficient` at age 0, fading linearly to `0` once age reaches `growthDurationTicks / growthRate`. Only active when `growthDurationTicks > 0`. |

## Predation (SPEC.md §4.8, Milestone 6)

`FishSystem.predate()` runs as a third per-tick pass, after movement/death and reproduction: any
fish with `dietPosition >= fish.minCarnivoryToHunt` scans nearby fish (within `fish.huntRadius`)
for the most *detectable* candidate small enough for its `mouthSize`, rolls whether it actually
notices that candidate this tick (camouflage/preference), then rolls whether the catch actually
lands (jaw strength vs. armor/spines, plus relative speed). See `docs/ARCHITECTURE.md` for the
full mechanics and `docs/DECISIONS.md` for why predation has no active chase steering (v1 is
opportunistic/proximity-based only — closer to the "ambush" end of SPEC.md §5.3's deferred hunting
style gene than "pursuit").

**Aposematism is possible, not guaranteed, with the current gene set.** SPEC.md §4.8 asks that
"bright warning colors plus toxicity should be able to evolve." The ingredients exist — high
`bodyHue` contrast raises detection, high `toxicity` punishes the attacker after a catch — but
there's no explicit "instinctive wariness of bright colors" gene, so avoidance can only emerge
indirectly: predators that keep attacking toxic, high-contrast prey lose energy and are
out-reproduced over generations by predators whose `preyColorPreference` happens to drift away
from that hue. This is a real, if slow, selection pressure, not a scripted one; a dedicated
toxin-wariness gene would strengthen it and is a natural extension if aposematism turns out not
to emerge readily on its own.

## What Milestone 7 added: sexual reproduction, mate choice, and species

`FishSystem.reproduce()` now branches per reproduction event (not per fish or per tick): a coin
flip against the parent's own `sexualReproductionTendency` gene picks asexual or sexual. Sexual
reproduction calls `findMate()`, which requires a candidate within `fish.mateSearchRadius` to be
simultaneously:

- **willing** — itself above its own `reproductionEnergyThreshold`;
- **compatible** — genetic distance (SPEC.md §5.2) within `fish.matingCompatibilityDistanceThreshold`,
  "what makes species real rather than just visual clusters" (SPEC.md §4.7); and
- **preferred** — within the searching fish's own `matePreferenceHue`/`matePreferenceStrength`
  window, i.e. assortative mating.

If no candidate clears all three, the reproduction attempt is simply skipped that tick — there is
**no asexual fallback** when a sexual attempt fails to find a mate. That's a deliberate design
choice, not an oversight: it's the only place `sexualReproductionTendency`'s cost actually shows
up (SPEC.md §5.3 calls out "asexual = fast, less variation" as the tradeoff), and a fallback would
erase it entirely. Preference-matching is one-sided per initiator (the searching fish's own
preference gates candidates; the reverse isn't checked when the *other* fish later gets its own
turn to reproduce), matching how the searching fish's `findMate()` scan already only evaluates
compatibility/willingness from its own perspective.

`com.fishsim.sim.species.SpeciesTracker` clusters the living population into species every
`species.reclusterIntervalTicks`, threshold-based (NEAT-style) against each species' representative
genome (a running centroid, not a fixed founder snapshot) within `species.compatibilityThreshold`.
Every fish records its `birthSpeciesId` at spawn time (its parent's species when it was born, or
its parent species' successor if reclustering has run since); when a fish's genome no longer
matches any existing species, it founds a new one whose `parentSpeciesId` is that recorded
`birthSpeciesId` — phylogeny is derived from lineage, not guessed from genetic distance at
clustering time. See `docs/ARCHITECTURE.md` for the clustering algorithm's bootstrap-pass subtlety
and `docs/DECISIONS.md` for the bug it took to get there.

## What Milestone 4 changed, and what selection actually did with it

SPEC.md §12 Milestone 4 asks to tie a full energy cost model to genes and *verify* — not assume —
that selection changes gene averages over time. `WorldSelectionTest`
(`sim/src/test/java/com/fishsim/sim/world/WorldSelectionTest.java`) does this by seeding a 50/50
mix of two genotypes and running real reproduction/death under `FishSystem`/`World` for tens of
thousands of ticks, then checking which genotype the survivors are dominated by.

The empirical result for `bodyLength` was, at first, the opposite of the initial guess. The
assumption going in was that scarcity should favor small bodies (lower absolute cost, and a
higher eating-rate ceiling "shouldn't matter" if there's little food to eat regardless). What
Milestone 4's original (moderate-scarcity) tuning actually showed: food regrows far slower than
*either* genotype can eat it once parked on a cell, so the eating-rate ceiling binds for both
genotypes even under scarcity — it's not "how much food exists" that limits intake, it's "how
fast you personally can eat what's in front of you," and that scales favorably with size. A large
body's absolute intake advantage dominated its absolute cost disadvantage.

Milestone 6 retuned the same test to much *more severe* scarcity (see `docs/DECISIONS.md` for
why — corpse-return recycling forced it), and the direction flipped back to the original guess:
at that severity, food is scarce enough that a fish rarely accumulates enough in one cell to hit
either genotype's eating-rate ceiling in the first place, so the ceiling stops mattering and small
bodies' lower absolute cost wins outright. Both results are "correct" — they're just different
points on the same underlying curve (scarcity severity vs. which side of the size tradeoff wins),
and the lesson is the same either way: SPEC.md §1 wants strategies to emerge from the actual
energy economics, not match a preconceived story, and that can include the story changing when the
scenario does. `metabolismRate`'s direction turned out to be similarly non-obvious (its speed
benefit — reaching sparse food patches first — mattered enough that a naive "scarcity always
favors frugal" test failed the other way before being redesigned around `bodyLength` instead,
which has a cleaner mechanism). If a future milestone's balance changes these dynamics again,
`WorldSelectionTest` should start failing and is the signal to re-examine this section, not
something to loosen until it's green again.

## Known simplifications (to revisit in later milestones)

- **Maturity age exists (`maturityAge`, Milestone 12) but not maturity *size*.** SPEC.md §5.3
  bundles them as one idea ("maturity age / size"); only the age half is implemented, since
  `bodyLength`/mass are fixed at birth (no growth model — see below), so there's no notion of a
  fish being "too small" yet independent of its age.
- **`visionRange` (Milestone 13) only scales STEERING/HYBRID mode's food-seeking cell search.**
  It deliberately does not touch `brainConfig.senseRadius` (the NEURAL-mode brain's own sensing
  range, shared and fixed across the whole population) or the separate `mateSearchRadius`/
  `huntRadius` used for reproduction and predation — each of those is a distinct sensing pathway
  with its own existing SPEC.md §5.3 gene candidates (field of view, lateral line, smell) rather
  than one that "vision range" alone should quietly absorb.
- **`bodyLength` maps to mass linearly**, not through a more realistic volume-like scaling
  (e.g. `length³`). Simple on purpose — see `docs/DECISIONS.md`.
- **Barriers don't check newborn placement.** A fish reproducing right next to a barrier could
  scatter a newborn inside it (`reproductionScatterRadius` isn't barrier-aware). Not fixed:
  narrow edge case, and the fish isn't stuck forever — it just can't move through the barrier
  from inside, so it either finds food where it is or starves, same as anywhere else.
- **Active hunting/chase steering exists (`huntingStyle`, Milestone 20) but defaults to off.** A
  fish with the default `huntingStyle=0` still doesn't move toward prey — predation is purely
  opportunistic proximity + a detection/catch roll each tick for the whole population until some
  of it evolves pursuit. See "What Milestone 20 added" below.
- **`growthRate` (Milestone 26) only affects a fading energy tax, not actual size.** A fish's
  `bodyLength`/mass is still fixed at birth for its entire life — `growthRate` speeds up or slows
  down how long a config-controlled "youth tax" applies, standing in for "reach adult size faster"
  without implementing a real growth curve. Also entirely opt-in (`fish.growthDurationTicks`
  defaults to `0`), so it's inert unless a world config explicitly enables it. See "What Milestone
  26 added" below.
- **Cannibalism penalty still uses raw genetic distance, not the `speciesId` a fish now actually
  carries.** Milestone 7 added a real species concept (`com.fishsim.sim.species`), but
  `resolveKill()` wasn't switched over to check `fish.speciesId(predator) == fish.speciesId(prey)`
  — species membership only updates every `species.reclusterIntervalTicks`, so it can lag a fast
  lineage split, while genetic distance is always current. Worth revisiting once it's clear which
  staleness matters more in practice.
- **Corpses return to the *same* algae/plant food grid**, not a distinct detritus food type. See
  `docs/DECISIONS.md`.
- **Only "new species" and "extinction" are logged as `SpeciesEvent`s.** SPEC.md §6 also lists
  "first carnivore lineage, population crash, barrier-caused divergence" as notable events worth
  logging; not implemented yet — would need dedicated detection logic (e.g. tracking whether any
  species' representative `dietPosition` has crossed `fish.minCarnivoryToHunt` for the first time)
  rather than falling out of clustering the way new-species/extinction do.
- **`species.json` records only the current representative genome, not a history of snapshots
  over time.** SPEC.md §6 asks for "representative genome snapshots over time"; `Species` only
  keeps its latest centroid (overwritten every reclustering pass). A full history would need
  either a snapshot log per species or periodic archiving — not needed until the UI's phylogenetic
  tree (Milestone 8) has something to actually show it with.
- **Senses are approximated via the existing spatial hash, not SPEC.md §4.5's distinct
  vision/lateral-line/smell model.** §4.5 describes vision as range + field-of-view-cone with
  camouflage-dependent detection, a lateral line for 360° movement detection regardless of light,
  and smell for long-range/low-precision food detection — three qualitatively different senses,
  each with its own gene set (§5.3's Senses table, none of which are implemented yet). Milestone
  9's brain inputs (`docs/ARCHITECTURE.md`) instead reuse the single `brain.senseRadius` spatial
  query already built for other purposes, with no FOV cone, no light-dependence, no
  camouflage-based detection *chance* the way predation's `detectionChance` has. A real senses
  model is a natural, still-open follow-up.
- **No NEAT-style topology evolution.** SPEC.md §4.6 explicitly calls this "a possible later
  extension" — `brain.hiddenLayerSize` is a fixed config value for the whole run, not itself
  evolvable, and no genome ever changes its network's shape.
- **`brain.mode` isn't a live UI toggle yet.** Milestone 8's World Controls panel exposes a few
  `FishConfig`/`GeneticsConfig` sliders for live editing; `BrainConfig.mode` isn't among them, so
  switching between steering/neural/hybrid means editing the config JSON and restarting, not a
  button mid-run (though `FishSystem.ensureBrain`'s lazy brain creation means the *engine* would
  handle a live mode switch safely if a UI control existed — see `docs/DECISIONS.md`).

## What Milestone 8 added: procedural rendering finally reads more genes

`core`'s `FishRenderer`/`FishSpriteCache` (SPEC.md §7.1) now draw a real body silhouette instead of
a flat triangle, reading `mouthSize` (mouth notch size), `spines` (dorsal spike count), `armor`
(scale-plating lines), and `toxicity` (a warning-band pattern erased into the shape above a
threshold) — the first time those Milestone 6 genes have had a visible effect beyond predation
math. `metabolismRate` also now drives tail fin size, a creative stand-in for SPEC.md §5.3's
undefined "tail and fin sizes" gene idea rather than adding a new gene just for cosmetics — a fast
fish looking like it has a bigger tail is a reasonable reading of "faster ... movement" made
visible. No gene changed *mechanically*; this only changed what already-existing genes look like.

## What Milestone 9 added: neural brains (opt-in, not a registry gene)

`brain.mode: NEURAL`/`HYBRID` (default `STEERING`, SPEC.md §4.6 Stage 2) gives each fish an
evolvable `NeuralBrain` — but its weights are explicitly **not** registered in `GeneRegistry`
(SPEC.md §5.1: "genes controlling neural weights ... live in a separate variable-length section
of the genome"). They mutate and cross over via their own `NeuralBrain.mutate`/`crossoverWith`
(the same Gaussian-noise-plus-rare-large-mutation and blended-crossover patterns every registry
gene already uses), inherited alongside the genome at every birth, but they don't show up in the
gene table above, don't factor into `GeneticDistance`/species clustering/mate compatibility, and
don't appear in the inspector's genome bars (Milestone 8) — only in `docs/ARCHITECTURE.md`'s
description of the brain system itself. See that doc for the full input/output list and how each
mode changes fish behavior, and `docs/DECISIONS.md` for the scoping calls behind it (why
"schooling urge" needed a small new cohesion force, why senses are approximated via the existing
spatial hash rather than SPEC.md §4.5's distinct vision-cone/lateral-line/smell model, why brain
mode isn't yet a live UI toggle).

## What Milestone 11 added: the first real "Behavior" category genes

`schoolingCohesion`/`schoolingAlignment` are the first genes in SPEC.md §5.3's "Behavior" table to
actually exist — every other Stage-1 steering force (wander, seek-food, separation) is still a
uniform `FishConfig` weight, not a per-fish gene, unchanged by this milestone. They fill a gap
SPEC.md §4.6 named explicitly from the start ("school (cohesion/alignment/separation)") but that
only ever had the separation third implemented, plus a brain-only cohesion stand-in from Milestone
9. See `docs/ARCHITECTURE.md` for the shared `schoolingVectors` mechanism both now use, and
`docs/DECISIONS.md` for why both default to `0` and the test-design bugs (a genetic-distance
species-clustering confound, then an out-of-sensing-range confound) found while verifying them.

## What Milestone 12 added: maturity age

`maturityAge` closes SPEC.md §5.3's "Maturity age / size" idea (the age half of it — see "Known
simplifications" above for why size isn't included) — the first gene that gates *whether*
reproduction can be attempted at all, not just *how well* it goes. Reproduction now checks
`fish.age(i) >= parent's maturityAge` before the existing `reproductionEnergyThreshold` check in
`FishSystem.reproduce()`. Defaulting to `0` (not a "typical" nonzero value) was a deliberate,
load-bearing choice, not just following the pattern several other genes already use: `sim:test`'s
existing reproduction tests run fish for only 150-200 ticks, well under any nonzero default that
would have looked "reasonable" in isolation — a default of `0` was the only choice that couldn't
retroactively slow down or break those unrelated tests' timing assumptions, and the full suite
confirmed it (passed unmodified, no re-tuning, on the first run after adding the gene). See
`docs/DECISIONS.md` for the reasoning behind modeling the "weaker parents" cost directly (a
permanent metabolic tax inversely scaled by `maturityAge`) rather than leaving it emergent, since
this simulation has no growth model for "weaker" to fall out of on its own.

## What Milestone 13 added: the first "Senses" category gene

`visionRange` is the first gene in SPEC.md §5.3's "Senses" table to actually exist. It's a
multiplier on the food-detection cell search `FishSystem.stepOneFish` already ran in
STEERING/HYBRID mode (previously a single fixed `config.senseRadius`, uniform across every fish)
— high-vision fish now scan a wider ring of algae cells for the best nearby food than
low-vision fish do, computed per-fish right where that scan happens rather than threading a new
parameter through `World`/`step()`.

Unlike the Behavior-category genes (`schoolingCohesion`/`schoolingAlignment`), there's no sensible
"off" value for vision — a multiplier of `0` would make every fish blind outright, not just
unevolved into a new ability, so it defaults to `1.0` (neutral) instead of `0`. That default
reproduces the exact fixed sense radius every fish already used, so it changes nothing for a
default-gened population — confirmed by the full test suite passing unmodified.

Cost (SPEC.md §5.3 Senses: "energy cost") is one-sided by design: only the range ABOVE the neutral
default is taxed (`visionRangeCostCoefficient × max(0, visionRange - 1.0)`), so staying at the
default is completely free and only evolving farther than it costs anything — matching how vision
range is described in the spec as a pure upgrade with a pure tax, unlike most other genes here
which trade one capability off against another.

## What Milestone 14 added: the first real predator-avoidance steering

`fleeDistance` gives STEERING/HYBRID mode fish an actual reaction to nearby danger for the first
time. Before this milestone, "threat" only existed as one of `evaluateBrain`'s NEURAL-mode sensory
inputs (`docs/GENES.md`'s known simplifications already noted "no active hunting/chase steering"
for predators; the prey side had the same gap in the other direction — a STEERING-mode fish never
reacted to a predator at all, regardless of proximity). `nearestThreat` (`FishSystem.java`) reuses
the exact same "could this candidate eat me" predicate `evaluateBrain`'s threat input already uses
(`candidateDiet >= minCarnivoryToHunt` and `selfMass <= theirMouthMass`), so the two code paths
agree on what counts as a threat.

Defaults to `0`, the same "hasn't evolved this yet" pattern as `schoolingCohesion`/`schoolingAlignment`
— confirmed against the full test suite, with one real exception found along the way (see below).

Cost (SPEC.md §5.3: "too early wastes feeding time") is structural, not a tax: fleeing and
food-seeking are mutually exclusive within `stepOneFish` — a fish that's actively fleeing this tick
skips its food-seeking logic entirely, rather than running both and pretending they're free to
combine. A larger `fleeDistance` means reacting to threats from farther away, including ones that
were never actually close enough to catch this fish, each one a missed feeding tick.

**A real, pre-existing test broke from registry growth alone** — the exact "adding a gene dilutes
an unrelated genetic-distance check" fragility this project hit once before in Milestone 7.
`SpeciesTrackerTest.newSpeciesRecordsTheFoundingFishsBirthSpeciesAsItsParent` diverged a test fish
on a single gene (`bodyLength`, at its max) sized to just barely clear `compatibilityThreshold`
(`0.15`) against the then-current registry size — margin of about `0.1523` vs `0.15`, under 2%.
Adding `fleeDistance` as gene #23 (`GeneticDistance` normalizes by `registry.size()`, see
`GeneticDistance.java`) pulled that specific comparison to `~0.1489`, just under the threshold,
so the test's divergent fish stopped founding a new species — nothing about `fleeDistance`'s own
behavior was involved; any 23rd gene, with any default, would have done the same. Fixed by
diverging on two widely-ranged genes (`bodyLength` and `maturityAge`) instead of one, for margin
that should survive quite a few more registry-growing milestones, not just today's gene count — see
`docs/DECISIONS.md` for the full reasoning and why the fix was to the test, not the gene.

## What Milestone 15 added: aggression, and predation's first real attempt cost

`aggression` gates whether a hunting-capable fish actually commits to an attack this tick at all
(SPEC.md §5.3: "likelihood to attack/chase") — before this milestone, every diet-eligible
STEERING-mode fish attempted an attack on its best-detected candidate every single tick, with no
notion of "choosing" to hold back. Unlike this session's more recent Behavior genes
(`schoolingCohesion`/`Alignment`, `fleeDistance`), which specifically default to `0`/neutral to
guarantee zero behavior change, `aggression` defaults to `0.7` — a genuine mid-range value, the
same kind of default `dietPosition`/`matePreferenceHue`/`jawStrength` have used since Milestone
4-7. There was no equivalent zero-regression option here: SPEC frames aggression's cost as
something *high* aggression pays, so a neutral-at-max default (mirroring `visionRange`'s `1.0`)
would have inverted the intended tradeoff direction, and a neutral-at-zero default would have
meant no predator ever attacks by default, breaking predation entirely.

This is also **predation's first real per-attempt cost**: before this milestone, a failed attack
(missed detection or missed catch) had no consequence at all beyond the missed opportunity — only
a *successful* catch had any energy cost (`toxicityDamage`, on the defender's side). Now every
lunge (`attemptAttack`, once detection succeeds) costs `attackAttemptEnergyCost` regardless of
outcome (SPEC.md §5.3: "energy spent"), and a failed catch specifically also costs
`failedAttackInjuryCost` (SPEC.md §5.3: "injury risk") — mirroring how `toxicityDamage` already
hits a *successful* attacker in `resolveKill`.

**Adding the gate broke four existing tests**, all for the same reason: each spawned a predator
with otherwise-default genes and a single- or few-tick scenario that assumed an attack always
happens given favorable detection/catch odds — with `aggression` defaulting to `0.7`, there was now
a real chance per tick the attempt never launches at all. Fixed by setting `AGGRESSION_INDEX = 1f`
on the shared `apexPredatorGenome()`/inline predator-genome helpers those tests already used,
since none of them were testing aggression itself — see `docs/DECISIONS.md` for the full reasoning.

## What Milestone 16 added: an energy cap, and fat storage capacity

Before this milestone, a fish's energy was completely unbounded — nothing stopped it from
accumulating an arbitrarily large reserve given enough uneaten food. `fatStorageCapacity`
introduces the simulation's first energy cap, clamped in both places energy can meaningfully jump
(`FishSystem.stepOneFish`'s per-tick update, and `resolveKill`'s predation gain) so a windfall
larger than the cap is simply wasted rather than banked — a literal mechanism for SPEC.md §5.3's
"survives famine": a higher cap means more banked reserve to draw on when food gets scarce later.

Reused `visionRange`'s exact "multiplier + one-sided tax" shape (Milestone 13) rather than making
the gene an absolute energy value directly, for the same structural reason: an absolute cap needs
to be set far above anything a default population could plausibly reach (`baseFatStorageCapacity =
1000`, verified against the full test suite and the headless run's own reported average energy per
fish, both far below it) so the cap itself never clips existing behavior — but a *cost* scaled
directly off that same far-above-baseline number would have been substantial even at the gene's
own default, the identical tension `visionRange`'s design note already worked through. The
multiplier (default `1.0`, neutral) plus one-sided tax (only the portion above `1.0` costs
anything) resolves it the same way: the cap is a no-op at default, and the cost is zero at default
too, with both only becoming real once the gene actually evolves away from baseline.

## What Milestone 17 added: prey size preference

`preySizePreference` closes SPEC.md §5.3 Diet's "prey size preference" idea by reusing
`detectionChance`'s existing "search image" pattern (Milestone 6's `preyColorPreference`) on a
second axis: relative size (a candidate's mass divided by the predator's own `maxPreyMass`
ceiling) instead of hue. A predator's detection roll now factors in how close a candidate's
relative size sits to this gene's value, on top of camouflage contrast and color preference —
whichever candidate best matches the predator's search image (color, size, or both) is the one
most likely to be attacked.

Unlike this session's zero-regression Behavior/Senses genes, this one changes an existing formula
(`detectionChance`'s sum) unconditionally, the same kind of real, measured default `aggression`
(Milestone 15) already accepted — verified by running the full test suite after adding it (0
failures, no existing test needed fixing this time, unlike aggression's four). Defaults to `0.5`
(no particular size bias), the same genuine mid-range default `preyColorPreference`/
`matePreferenceHue` already established back in Milestone 4-7, not a neutral-by-construction one.

## What Milestone 18 added: preferred depth

`preferredDepth` closes SPEC.md §5.3 Behavior's "preferred depth" idea, using this codebase's
existing `y`-as-depth convention (SPEC.md §4.9: `y=0` shallow/surface, `y=worldHeight` deep) rather
than introducing a separate coordinate system. `FishSystem.stepOneFish` adds a constant-magnitude
pull toward `preferredDepth * worldHeight` alongside wander/seek-food/schooling — unlike those
forces, there's no "off" state to gate behind (every fish has *some* depth it's steering toward,
the same way every fish already has some `optimalTemperature`), so this one always runs. Its
default (`0.5`, mid-water) is a genuine value rather than a neutral one, the same kind of default
`preySizePreference` (Milestone 17) just established for this session's more recent genes.

The cost is deliberately not a direct tax, unlike most of this session's other additions: SPEC.md
§5.3 frames it as "environment-dependent," so a fixed depth preference is only ever as good as
whatever that depth's actual temperature/food happen to be relative to this fish's own
`optimalTemperature`/`dietPosition` — an emergent opportunity cost that falls out of the existing
temperature-by-depth gradient and algae distribution, the same pattern `schoolingCohesion`/
`Alignment`'s cost already uses, rather than a bolted-on coefficient.

## What Milestone 19 added: territoriality, reinterpreted for a world with no burrows

`territoriality` closes SPEC.md §5.3 Behavior's "territoriality" idea, but deliberately not as a
literal "remembered home location" — this simulation has no burrows, nests, or other fixed
structures a fish could return to (SPEC.md §5.3's own "ideas to consider" list separately suggests
burrowing as a distinct future gene), so a "home area" worth defending isn't really distinct from
"the space this fish currently occupies." Implemented that way: `FishSystem.stepOneFish`'s existing
separation loop (Milestone 2, the same spatial query every fish already runs every tick) gained an
extra repulsion term against same-species neighbors specifically, scaled by this gene, riding the
same query rather than adding a second one or a persisted per-fish "home" field.

A persisted home location was considered and rejected: it would have meant threading a new field
through `FishPopulation` (allocation, spawn, swap-remove, capacity growth) *and* both save/load
paths (`WorldSnapshot.FishRecord`, `WorldSave.FishRecord`) — exactly the kind of multi-site change
that already caused a real bug once this session (`wanderAngle` was missing from `WorldSave` until
`WorldSaveTest` caught it, Milestone 10). Reusing the existing separation query avoids that surface
entirely for a gene whose behavioral intent (repel same-species intruders) doesn't actually need a
remembered location to express.

Defaults to `0` (no extra push beyond what every fish already gets from ordinary separation), the
same pattern `schoolingCohesion`/`Alignment`/`fleeDistance` use. Cost ("fights cost energy") is
charged once per tick, not per neighbor, specifically when a same-species neighbor was close enough
to trigger the extra push that tick — no conflict, no cost, rather than a flat permanent tax.

## What Milestone 20 added: the first active hunting movement

`huntingStyle` closes SPEC.md §5.3 Behavior's "hunting style" idea and gives predation its first
active pursuit movement — `docs/GENES.md`'s "known simplifications" section had flagged "no active
hunting/chase steering" as a real gap since Milestone 6 (predation was purely opportunistic
proximity plus a detection/catch roll each tick; a carnivore never moved toward prey). A new
`nearestPrey` helper (mirroring `fleeDistance`'s `nearestThreat` almost exactly, but finding the
nearest *catchable* fish instead of the nearest *threat*) backs a pursuit force in
`FishSystem.stepOneFish`, gated behind both a non-zero gene value and the same
`minCarnivoryToHunt` diet eligibility `attemptAttack` already uses. `attemptAttack` itself — the
detection/catch rolls, `maxHuntCandidatesPerAttempt`'s performance cap, everything about whether a
lunge actually lands — is completely unaffected by this gene; `huntingStyle` only changes whether a
predator closes distance on a candidate before that existing mechanism runs.

Defaults to `0` (pure ambush — stay put, exactly the predation behavior every fish already had
before this gene existed), the same zero-regression pattern `fleeDistance` established. Cost
(SPEC.md §5.3: "ambush needs camouflage; pursuit needs speed") is deliberately not a direct tax:
closing distance on prey means covering ground, so a pursuing fish simply pays the same
`movementCost` formula (speed² × mass) every fish already pays for moving at all — an emergent
cost from existing physics, the same pattern `fleeDistance`'s and `preferredDepth`'s costs use,
rather than a bolted-on coefficient.

## What Milestone 21 added: a day/night cycle, and activity cycle

SPEC.md §5.3 explicitly notes activity cycle "needs day/night cycle" — this milestone builds both.
`EventScheduler` gained a third cyclic modulation alongside its existing seasons/climate-shift
(Milestone 10): a sin-based light multiplier, same shape as the seasonal temperature/growth
oscillation, just on a much shorter period (`dayNightPeriodTicks`, default 900 ticks vs. a
season's 9000). `Environment.lightAt` — which already existed as a NEURAL-mode brain input but was
otherwise static (only depth attenuation, no time variation) — now folds in a `globalLightMultiplier`
the same way `temperatureAt`/`algaeGrowthMultiplierAt` already fold in their own global fields.
Disabled by default (`dayNightEnabled = false`), the same opt-in pattern seasons already use, so a
config that never mentions it sees identical behavior to before this field existed.

`activityCycle` (a preferred light level, 0 nocturnal .. 1 diurnal) is compared every tick against
the actual light level at the fish's position. Defaults to `1.0`, which exactly matches this
simulation's surface light (`biome.light = 1.0`, no depth, no day/night cycle) — the same "default
equals the unmodified baseline exactly" property `optimalTemperature` (default 15, matching the
default biome's own temperature at y=0) established back in Milestone 4. The cost is a direct tax
scaled by mismatch (SPEC.md §5.3: "matches or mismatches sense genes," read here as a general cost
of being active at the wrong time rather than a literal rewire of the detection formulas
`preyColorPreference`/`preySizePreference` already use) — deliberately *not* zero-cost at the
default in every case, unlike this session's more recent zero-regression Behavior genes: light
dims with depth exactly the way temperature drops with it, so a deep-water fish pays a small real
cost even at `activityCycle`'s own default, before a day/night cycle is ever turned on.

## What Milestone 22 added: parental care, modeled at birth rather than as a guarding state

`parentalCare` closes SPEC.md §5.3 Behavior's "parental care" idea, but deliberately as a
one-time investment at the reproduction event rather than an ongoing "this fish is currently
guarding" behavior state. `FishSystem.reproduce()` already computes each offspring's starting
energy from the parent's `eggEnergy` gene and charges the parent `clutchSize × eggEnergy` for it —
`parentalCare` extends both numbers: offspring get `parentalCareEnergyBonusPerOffspring ×
parentalCare` extra starting energy (a direct, measurable survival boost — more energy at birth is
more ticks of basal metabolism survived before the first meal), and the parent pays an additional
one-time `parentalCareGuardingCost × parentalCare` for the whole brood, standing in for "parent
can't feed while guarding" without literally modeling a guarding period.

A persistent per-fish "guarding" state (parallel to `wanderAngle`'s own per-tick persistence, or
`territoriality`'s rejected "remembered home" idea) was considered and rejected for the same
reason `territoriality` avoided one: it would have meant a new field threading through
`FishPopulation`'s arrays *and* both save/load DTOs (`WorldSnapshot.FishRecord`,
`WorldSave.FishRecord`) — the exact multi-site surface that already produced a real bug this
session (`wanderAngle` missing from `WorldSave`, Milestone 10). Modeling the whole gene as a single
reproduction-event transaction sidesteps that persistence risk entirely, the same tradeoff
`territoriality` made by riding the existing separation query instead of tracking a home location.

Defaults to `0` (no bonus, no extra cost — today's reproduction behavior exactly), the same
zero-regression pattern `schoolingCohesion`/`fleeDistance` use.

## What Milestone 23 added: color discrimination, scoped to one term only

`colorDiscrimination` closes SPEC.md §5.3 Senses' "color discrimination" idea, implemented as a
multiplier on `detectionChance`'s camouflage-contrast term specifically — not the whole formula.
`detectionChance` had already grown two other additive terms this session (`preyColorPreference`,
Milestone 6; `preySizePreference`, Milestone 17), and `docs/DECISIONS.md`'s Milestone 21 entry had
already flagged the risk of a third gene interacting with that same formula as something to avoid
without a real reason. Scoping this gene to only the `contrast` term it's actually about — "see
through camouflage" is specifically a contrast-sensing claim, not a preference or size-judgment one
— keeps the other two terms exactly as tuned, with no compounding to reason about.

Defaults to `1.0` (neutral, reproduces today's contrast weighting exactly), the same one-sided-tax
shape `visionRange` established for this category back in Milestone 13, verified against the full
test suite (0 existing tests needed fixing). Only the predator-detection half of SPEC's "see
through camouflage, judge mate colors" is implemented — the mate-judgment half is left out, the
same kind of partial implementation `maturityAge` chose for "maturity age / size" (only the age
half).

## What Milestone 24 added: lateral line sensitivity, extending an existing sense rather than a new one

`lateralLineSensitivity` closes SPEC.md §5.3 Senses' own entry, implemented as an extension of
`fleeDistance`'s existing detection radius (`nearestThreat`, Milestone 14) rather than a second,
independent detection channel that could trigger fleeing on its own. "Detect nearby movement in
any light" is satisfied by construction — the bonus radius is a flat number, with nothing in its
computation touching `Environment.lightAt` at all, unlike `visionRange`/`colorDiscrimination`
which are explicitly about *seeing*.

This means the gene only does anything when paired with a nonzero `fleeDistance`: `nearestThreat`
is only ever called when `fleeDistance > 0` to begin with, so a fish still at that gene's own
default gets nothing from any amount of `lateralLineSensitivity` — the two zero defaults compound
to no effect, verified against the full test suite (0 existing tests needed fixing). Cost mirrors
`jawStrength`/`spines`/`toxicity`'s existing upkeep pattern (a constant per-tick tax, paid whether
or not a threat happens to be in range to benefit from it this tick) rather than the one-sided-tax
shape `visionRange`/`colorDiscrimination`/`fatStorageCapacity` use — the more apt precedent here,
since this gene's neutral "hasn't evolved" value is `0`, not `1.0`.

## What Milestone 25 added: field of view, traded for range instead of taxed

`fieldOfView` closes SPEC.md §5.3 Senses' own entry. Unlike `visionRange`/`colorDiscrimination`
(whose "hasn't evolved this" state is a `1.0` multiplier that's cheap to leave alone) or
`lateralLineSensitivity`/`territoriality` (whose neutral state is `0`, a structure that isn't
there yet), `fieldOfView`'s SPEC-described benefit (wider awareness) and its own natural default
(a fish that hasn't specialized should plausibly see in all directions, `1.0`) are the *same*
value — there's no "hasn't evolved this" state distinct from "already has the described benefit."
Rather than force a real default-cost design (the path `aggression`/`activityCycle` took), this
gene resolves the tension structurally: the cost is a *foregone* detection-range bonus, not
anything charged to a wide-FOV fish. A narrower cone (`fieldOfView` below `1.0`) receives
`effectiveRadius × (1 + fieldOfViewAcuityBonus × (1 - fieldOfView))` — more reach within a smaller
slice of the world — while `1.0` gets the bonus's `0` case exactly, leaving both the angular
coverage *and* the radius completely unchanged from before this gene existed (verified against the
full test suite; the geometry guarantees it, not just the measurement).

Only narrows `nearestThreat` (`fleeDistance`'s own detection, Milestone 14), not
`nearestPrey`/`huntingStyle`'s — the same one-pathway scoping `colorDiscrimination` used for
`detectionChance`'s contrast term. Heading is derived from velocity, falling back to `wanderAngle`
when nearly stationary — reusing `evaluateBrain`'s existing NEURAL-mode heading computation
verbatim rather than inventing a second way to ask "which way is this fish facing."

Testing caught two bugs in the test file itself, not in production code — worth recording since
both stemmed from forgetting an already-existing mechanic was still active. First, the test fish
started exactly at `worldHeight / 2`, which is `preferredDepth`'s own default target (Milestone
18) — the moment the fish drifted off that exact point, the always-on depth-seeking pull
reasserted itself and confounded the measurement; fixed by setting `preferredDepthWeight = 0` for
the test. Second, one test's assertion direction was simply backwards: with the prey already
drifting *toward* the threat (by construction, to give the range bonus something to prove), a
correctly-fleeing fish ends up *farther* from an undetected baseline that keeps closing in freely,
not closer — the initial assertion had the inequality flipped.

## What Milestone 26 added: growth rate, without a growth model

`growthRate` closes SPEC.md §5.3 Physiology's "growth rate" idea, but deliberately without
building the growth model that a literal reading would need. `bodyLength`/mass are cached once at
spawn in `FishPopulation` and read by movement cost, basal metabolism, eating rate, `maxPreyMass`,
and predation eligibility — making a fish's size actually change over time would mean touching
every one of those call sites, a far larger and riskier change than this gene's own scope
justifies, especially for a gene whose SPEC.md §5.3 entry is one line among many.

Instead, `growthRate` speeds up or slows down a fading "youth tax" derived from the fish's own
`age` (already-tracked, already-persisted data — no new per-fish state, so no repeat of the
`wanderAngle`/`WorldSave` persistence risk `territoriality` and `parentalCare` both avoided): a
fixed `growthCostCoefficient` at age `0`, linearly fading to `0` once age reaches
`growthDurationTicks / growthRate`. The benefit ("reach adult size faster") is represented as an
opportunity cost — a fast-growing fish simply finishes paying the tax sooner — the same
emergent-benefit framing `huntingStyle`'s cost and `preferredDepth`'s cost both use.

Entirely opt-in: `fish.growthDurationTicks` defaults to `0`, the same "off by default" pattern
`EventsConfig.seasonsEnabled`/`dayNightEnabled` already established for optional environmental
mechanics (Milestones 10 and 21) — chosen here because charging every newly-spawned fish in every
existing test a real tax at any default `growthRate` value would have meant re-verifying
timing-sensitive assertions throughout the suite, for a gene whose other half (actual size change)
isn't even implemented. Verified with `growthDurationTicks` explicitly set in dedicated tests, the
same way `EventSchedulerTest` explicitly enables seasons/day-night to test them at all.

See `SPEC.md` §5.3 for the full long-term gene list this will keep drawing from.
