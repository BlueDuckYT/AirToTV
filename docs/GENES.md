# Genes

Milestone 3 (Genetics) introduces the gene registry, starting with six genes; Milestone 5 added
two more (`optimalTemperature`, `temperatureTolerance`); Milestone 6 added seven predation genes
(`dietPosition`, `mouthSize`, `jawStrength`, `armor`, `spines`, `toxicity`,
`preyColorPreference`). All are registered in `com.fishsim.sim.genetics.GeneRegistry.STANDARD`
(`sim/src/main/java/com/fishsim/sim/genetics/GeneRegistry.java`), in the order below — that
registration order is a gene's index into every `Genome`'s value array (SPEC.md §5.1).

Genomes are haploid; reproduction is asexual-only so far (clone + mutation, SPEC.md §4.7).
Sexual reproduction arrives in Milestone 7.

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

- **No maturity age.** A fish can reproduce as soon as it has enough energy, regardless of age.
  SPEC.md §5.3 lists a maturity age/size gene as a starting-point idea; not added yet.
- **`bodyLength` maps to mass linearly**, not through a more realistic volume-like scaling
  (e.g. `length³`). Simple on purpose — see `docs/DECISIONS.md`.
- **Barriers don't check newborn placement.** A fish reproducing right next to a barrier could
  scatter a newborn inside it (`reproductionScatterRadius` isn't barrier-aware). Not fixed:
  narrow edge case, and the fish isn't stuck forever — it just can't move through the barrier
  from inside, so it either finds food where it is or starves, same as anywhere else.
- **No active hunting/chase steering.** A carnivorous fish doesn't move toward prey; predation is
  purely opportunistic proximity + a detection/catch roll each tick. SPEC.md §5.3 lists "hunting
  style: ambush (wait) vs. pursuit (chase)" as a future gene — v1 predation behaves like a
  population entirely of ambush hunters. See `docs/DECISIONS.md` for why.
- **No prey size *preference*, only a hard mouth-size limit.** SPEC.md §5.3 lists a separate
  "prey size preference" gene (targeting small vs. large within what's catchable); not added —
  `mouthSize` alone already creates a real tradeoff (bigger mouth reaches more potential prey but
  costs nothing extra to have, so there's no pressure *against* a large mouth on its own besides
  what bodyLength already costs).
- **Cannibalism penalty uses genetic distance as a species proxy**, not an actual species concept
  (Milestone 7). See `docs/DECISIONS.md`.
- **Corpses return to the *same* algae/plant food grid**, not a distinct detritus food type. See
  `docs/DECISIONS.md`.

See `SPEC.md` §5.3 for the full long-term gene list this will keep drawing from.
