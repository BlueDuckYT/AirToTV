# Genes

Milestone 3 (Genetics) introduces the gene registry, starting with six genes; Milestone 5 added
two more (`optimalTemperature`, `temperatureTolerance`). All are registered in
`com.fishsim.sim.genetics.GeneRegistry.STANDARD`
(`sim/src/main/java/com/fishsim/sim/genetics/GeneRegistry.java`), in the order below — that
registration order is a gene's index into every `Genome`'s value array (SPEC.md §5.1).

Genomes are haploid; reproduction is asexual-only so far (clone + mutation, SPEC.md §4.7).
Sexual reproduction arrives in Milestone 7.

As of Milestone 4, `bodyLength` and `metabolismRate` each carry both a cost *and* a benefit, so
selection has a real tradeoff to weigh rather than a one-directional pressure toward a gene's
minimum. See "What Milestone 4 changed" below for what those benefits are and what running actual
selection against them showed.

| Gene | Category | Range | Default | Effect | Cost / tradeoff |
|---|---|---|---|---|---|
| `bodyLength` | morphology | `[0.4, 2.5]` | `1.0` | Doubles as body mass, which drives basal metabolism (`mass^0.75`), movement cost (`speed² × mass`), and — since Milestone 4 — the per-tick eating-rate ceiling (`eatRate × mass^0.75`). Also scales draw size in `core`'s `FishRenderer`. | Strictly higher basal and movement cost. Offset by a higher eating-rate ceiling — see below for which one wins and why. |
| `bodyHue` | morphology | `[0, 1]` | `0.55` | Hue fraction used for procedural rendering color (SPEC.md §7.1) — fish with different genomes look different at a glance. | Purely cosmetic for now. Camouflage/signaling costs arrive with biomes (Milestone 5) and predation (Milestone 6) — see SPEC.md's predator prey-color-preference idea. |
| `metabolismRate` | physiology | `[0.003, 0.03]` | `0.01` | Basal metabolism per tick = `metabolismRate × mass^0.75` (Kleiber's law, SPEC.md §4.1). Since Milestone 4, also scales max speed/acceleration relative to the registry default (SPEC.md §5.3: "faster energy use, faster ... movement"). | Directly costs energy every tick. Offset by faster swimming — see below. |
| `optimalTemperature` | physiology | `[0, 30]` | `15` | Preferred temperature (SPEC.md §4.9/§5.3); the environment's actual temperature comes from a fish's biome and depth (`Environment.temperatureAt`, Milestone 5). | A penalty (`temperaturePenaltyCoefficient × deviation²`) grows once the local temperature is farther than `temperatureTolerance` from this value. No single value is optimal everywhere the world's gradient and biomes cover, so this creates real spatial selection pressure instead of converging on one value. |
| `temperatureTolerance` | physiology | `[1, 15]` | `5` | Half-width of the penalty-free zone around `optimalTemperature`. | A small constant metabolic tax scaled by this gene (`temperatureToleranceCostCoefficient × tolerance`), charged every tick even exactly at the optimum — otherwise wider tolerance would be a free upgrade and just max out. |
| `clutchSize` | reproduction | `[1, 6]` | `2` | Offspring produced per reproduction event (rounded to nearest integer). | More offspring means less energy invested in each one — the parent pays `clutchSize × eggEnergy` total. |
| `eggEnergy` | reproduction | `[1, 10]` | `4` | Energy given to each offspring at birth, paid by the parent. | Higher means stronger offspring but fewer fit in one reproduction event's energy budget. |
| `reproductionEnergyThreshold` | reproduction | `[5, 50]` | `15` | Minimum energy a fish must have stored before it reproduces. | Low means breeding often but risking the parent's own survival; high means waiting for a surplus that may never come. |

## What Milestone 4 changed, and what selection actually did with it

SPEC.md §12 Milestone 4 asks to tie a full energy cost model to genes and *verify* — not assume —
that selection changes gene averages over time. `WorldSelectionTest`
(`sim/src/test/java/com/fishsim/sim/world/WorldSelectionTest.java`) does this by seeding a 50/50
mix of two genotypes and running real reproduction/death under `FishSystem`/`World` for tens of
thousands of ticks, then checking which genotype the survivors are dominated by.

The empirical result for `bodyLength` was the opposite of the first guess. The assumption going
in was that scarcity should favor small bodies (lower absolute cost, and a higher eating-rate
ceiling "shouldn't matter" if there's little food to eat regardless). What actually happens: food
regrows far slower than *either* genotype can eat it once parked on a cell, so the eating-rate
ceiling binds for both genotypes even under global scarcity — it's not "how much food exists" that
limits intake, it's "how fast you personally can eat what's in front of you," and that scales
favorably with size. A large body's absolute intake advantage dominated its absolute cost
disadvantage in every scarcity configuration tried. See `docs/DECISIONS.md` for the numbers.

This is treated as a real finding, not a bug: SPEC.md §1 explicitly wants strategies to "emerge
from genetics, energy economics, and environmental pressure," not match a preconceived story.
`metabolismRate`'s direction turned out to be similarly non-obvious (its speed benefit — reaching
sparse food patches first — mattered enough that a naive "scarcity always favors frugal" test
failed the other way before being redesigned around `bodyLength` instead, which has a cleaner
mechanism). If a future milestone's balance changes these dynamics, `WorldSelectionTest` should
start failing and is the signal to re-examine this section, not something to loosen until it's
green again.

## Known simplifications (to revisit in later milestones)

- **No maturity age.** A fish can reproduce as soon as it has enough energy, regardless of age.
  SPEC.md §5.3 lists a maturity age/size gene as a starting-point idea; not added yet.
- **`bodyLength` maps to mass linearly**, not through a more realistic volume-like scaling
  (e.g. `length³`). Simple on purpose — see `docs/DECISIONS.md`.
- **`bodyHue` still has no cost.** Biomes now have a `backgroundHue` (Milestone 5), the other half
  of what camouflage needs, but nothing reads it against a fish's `bodyHue` yet — that needs
  predation (detection probability, Milestone 6), including a user-requested predator
  prey-color-preference gene, noted in SPEC.md's ideas list.
- **Barriers don't check newborn placement.** A fish reproducing right next to a barrier could
  scatter a newborn inside it (`reproductionScatterRadius` isn't barrier-aware). Not fixed:
  narrow edge case, and the fish isn't stuck forever — it just can't move through the barrier
  from inside, so it either finds food where it is or starves, same as anywhere else.

See `SPEC.md` §5.3 for the full long-term gene list this will keep drawing from.
