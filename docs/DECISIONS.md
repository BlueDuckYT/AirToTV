# Decisions

Places where a design choice in `SPEC.md` turned out to need a concrete pick the spec left open,
or where we deviated from the obvious reading — and why (SPEC.md §13).

## Milestone 1

**Gson for config JSON in `sim`, not LibGDX's `Json`.** `sim` must never depend on LibGDX
(SPEC.md §3.1), so `com.badlogic.gdx.utils.Json` isn't available to it. Gson is a small,
well-established, dependency-light JSON library that works the same in a unit test, the headless
CLI, and eventually inside `core`. `core`/`lwjgl3`/`headless` could still use LibGDX's `Json` for
anything LibGDX-specific later, but sharing one JSON library for `SimConfig` avoids maintaining
two parsers for the same file format.

**`headless` does not use `gdx-backend-headless`.** The gdx-liftoff scaffold generated a
headless module that runs an `ApplicationListener` through LibGDX's headless backend. Since
`sim` has no LibGDX dependency and the headless runner (SPEC.md §8) only needs to construct a
`World`, loop `step()`, and write files, pulling in the LibGDX application lifecycle added
nothing but startup overhead and an extra dependency on `core`. `headless` is now a plain Java
`application` module depending only on `sim`.

**Package base renamed from `io.github.some_example_name` to `com.fishsim`.** Purely a scaffold
default; renamed for readability once real modules existed.

**`FixedTimestepAccumulator` lives in `sim`, not `core`.** It's pure math (converts real delta
time into a tick count) with no LibGDX dependency, so it can be unit tested directly and reused
by any future driver (headless real-time throttling, a test harness) without pulling in
rendering code.

## Milestone 2

**Algae grid stores energy directly, not a separate "density" unit.** SPEC.md §4.2 describes
algae growing/spreading as "density," but since the only thing that ever happens to a cell's
value is growth, diffusion, and being eaten for energy, adding a separate `energyPerDensityUnit`
conversion constant would just be an extra number to keep in sync for no behavioral difference.
If a future milestone needs "density" as a distinct concept (e.g. visually thicker algae vs. how
nutritious it is), it can be added then.

**Diffusion is an exact per-edge energy flux, not a neighbor-average blur.** A "move toward the
average of my neighbors" diffusion (the more obvious first implementation) does not conserve
total energy exactly on a finite grid — cells near the boundary have fewer neighbors, so their
share of the exchange is asymmetric, and the discrepancy compounds over many ticks. Visiting each
grid edge exactly once and moving `spreadRate * (neighbor - self)` across it is conservative by
construction (whatever leaves one side of an edge enters the other), regardless of grid shape.
This matters here specifically because `WorldEnergyConservationTest` (SPEC.md §11) needs a mode
where total energy is provably non-increasing.

**A fish's stored energy is destroyed on death, not returned to the algae grid.** SPEC.md §4.2
describes corpses/detritus decaying back into nutrients, but that's explicitly a Milestone 6
(Predation) feature. Until then, death is a one-way energy sink. This is still consistent with
"no energy created from nothing" (SPEC.md §11) — the conservation test only requires total energy
to never *increase* without growth, which holds; it just means long runs without reproduction
(Milestone 3) will show system energy trending down as the initial cohort ages out. See
`docs/ARCHITECTURE.md`.

**Fish energy is currently unbounded.** With no reproduction yet to spend surplus energy on, a
well-fed fish just accumulates it indefinitely (bounded in practice only by how fast algae
regrows and how many fish are competing for it). Milestone 3's reproduction energy threshold
gives it somewhere to go; no cap was added in the meantime since it would be an arbitrary number
solving a problem the next milestone solves properly.

**Spatial hash is used for fish-fish neighbor queries, not food lookups.** SPEC.md §4.4 requires
spatial partitioning for "sensing, predation, mating, and schooling queries," and separation
(a form of schooling) is the one fish-fish query that exists this milestone. Food doesn't need
it: `AlgaeGrid` is already a grid, so a fish looks up its own or a nearby cell directly instead of
inserting food into a second, redundant spatial index.

**Default fish movement was retuned after visual feedback ("fish move very slowly").** The
initial `FishConfig` defaults were a reasonable-looking first guess but were wrong in a
non-obvious way: `wanderJitter` (how fast a fish's wander heading re-randomizes) was large enough
that the heading decorrelated in essentially one tick, while `dragRetentionPerTick` gives
velocity a many-tick relaxation time. A rapidly-rotating force can't build up speed in a
damped system the way a steady one can — measured average speed (headless `fish avg speed`
stat) was ~9 world units/sim-second against a ~60-unit cap, i.e. crossing a 1000-unit world took
well over a minute at 1x. Dropping `wanderJitter` from `0.6` to `0.15` (so headings stay coherent
for several ticks, comparable to the drag relaxation time) roughly doubled measured average speed
to ~20 with the same force budget, on top of raising `maxSpeed`/`maxAcceleration` and lowering
`movementCostCoefficient` so the higher speeds stay energetically sustainable. Lesson for tuning
any future steering behavior: check a force's *decorrelation* time against the physics system's
*relaxation* time, not just its magnitude — verified via the headless `fish avg speed` stat
(`FishPopulation.averageSpeed()`) rather than eyeballing the renderer.

## Milestone 3

**`bodyLength` maps to mass linearly, not `length³`.** A cube-law volume-to-mass scaling would be
more realistic, but it's an extra constant to tune for no behavioral difference at this stage
(genes aren't tied to a full tradeoff model until Milestone 4 anyway — see docs/GENES.md's "Known
simplifications"). Revisit alongside Milestone 4's energy-model pass if the linear mapping turns
out to make selection on body size behave oddly.

**`fish.maxPopulation` is a hard cap, added reactively.** Testing this milestone's headless
runner surfaced a real problem: with reproduction now spending energy roughly 1:1 into offspring
(a clutch's total cost equals what its members receive) and no maturity age or density-dependent
cost, population growth is essentially unbounded until food scarcity forces it down — and
unbounded growth ran straight into a second problem (see below) before that natural check could
kick in. A 20,000-tick run reached 18,500+ fish by tick 3,400 with algae crashed to near-zero and
still climbing. SPEC.md §11 explicitly requires population "does not go extinct or explode
unboundedly," so this needed a fix now, not a deferral. `maxPopulation` (default 5000, matching
the SPEC.md §10 real-time performance target) is a blunt stopgap — reproduction just stops past
the cap — not emergent carrying capacity. The real fix (Milestone 4's fuller energy/tradeoff
model, and/or a maturity-age gene so newborns can't immediately re-reproduce) should make the cap
rarely or never binding in practice; until then it's what keeps a long run finite.

**Known follow-up: dense fish clustering degrades spatial-hash query performance.** With the
population cap in place, a 30,000-tick run still slowed from >100,000 ticks/sec (low population)
to ~600 ticks/sec (population near the 5000 cap) — both bounded and fine for headless/real-time
use (well above the 30 ticks/sec real-time target), but a real inefficiency. Likely cause:
offspring spawn within `reproductionScatterRadius` (10 units) of their parent and wander with a
now-coherent, slow-turning heading (see the movement-tuning entry above), so population growth
concentrates fish into small regions faster than they disperse — some `SpatialHash` buckets end
up holding a large fraction of the population, making separation queries against them closer to
O(n) than O(1). Not fixed here (out of Milestone 3's scope), but worth remembering for Milestone
10's dedicated performance pass: options include capping candidates considered per query, biasing
newborn placement to spread out more, or a stricter density-dependent death/reproduction cost.

## Milestone 4

**bodyLength's benefit is a higher eating-rate ceiling, scaled the same way as its metabolic
cost.** `eatRate` is now multiplied by `mass^0.75` (same exponent Kleiber's law already used for
basal metabolism), so a cell's intake cap scales with body size instead of being flat. Chose the
same exponent deliberately — it keeps the basal-cost-to-intake-ceiling *ratio* size-independent,
so the real tradeoff comes from movement cost (linear in mass, not `mass^0.75`) and from
reproduction thresholds being flat absolute energy amounts rather than mass-scaled. A flat
`eatRate` (Milestone 2/3's version) would have made bodyLength pure cost with no offsetting
benefit at all, guaranteeing selection would just drive it to the minimum — the exact problem
this milestone exists to fix.

**metabolismRate's benefit is a speed/acceleration multiplier relative to the registry
default.** `FishPopulation` caches `speedMultiplier = metabolismRate / METABOLISM_RATE_DEFAULT`
at spawn (alongside mass and metabolismRate, for the same reason: keep the per-tick hot loop from
touching a `Genome` object). `FishSystem` multiplies `maxSpeed`/`maxAcceleration` by it. Directly
implements SPEC.md §5.3's physiology table entry: "faster energy use, faster growth and movement."

**`WorldSelectionTest` measures the actual selection direction instead of asserting an assumed
one — and the result changed the test's design twice.** SPEC.md §12 requires *verifying* that
selection changes gene averages, not just wiring up costs and benefits and hoping. First attempt:
let a single founder population accumulate variance via ordinary mutation under a scarce
environment and check whether the mean metabolismRate drifted down. It drifted down, but only
~2-4%, far short of a confident signal, and took a long time to compile even that much variance.
Second attempt: seed a 50/50 mix of a low- and high-metabolismRate genotype directly (cleaner
signal, same idea SPEC.md §11 suggests for the speciation test — "synthetic populations with two
clearly separated gene clusters") and measure which one the survivors are dominated by. Result:
*high* metabolism won under the scarcity configuration tried — the speed benefit (reaching sparse
food patches before competitors) outweighed the constant cost, the opposite of the assumption
going in. Third attempt: same two-genotype approach but with `bodyLength`. Result: *large* bodies
won decisively (mean drifted from 1.45, the 50/50 midpoint, to 2.47, near the 2.5 maximum) — again
the opposite of "scarcity favors small," because (see docs/GENES.md) the eating-rate ceiling binds
even under scarcity since food regrows far slower than either genotype can eat a cell once there.

None of these reversals are bugs. They're the actual point of writing the test empirically rather
than asserting a hand-derived prediction: SPEC.md §1 wants strategies to emerge from the energy
economics, not from what seemed intuitive while writing the formulas. `WorldSelectionTest` now
asserts the *measured* direction (large bodies win) with a large margin (>15% shift, actual ~70%),
so it stays a meaningful regression check — if a future change to the cost/benefit balance flips
this result again, that's a signal to re-verify and re-document, not to just flip the assertion
back without checking why.

**Selection tests are slow (tens of seconds up to ~2 minutes) and deliberately not the common
case.** Reaching a
population-wide equilibrium under real reproduction/death takes tens of thousands of ticks;
that's inherent to testing an emergent property empirically rather than a unit-level formula. Kept
to a single test (`WorldSelectionTest`) covering both the requirement and a concrete example,
rather than one per gene, to keep `sim:test`'s normal runtime reasonable.

## Milestone 5

**PNG map format via `javax.imageio`, not LibGDX.** SPEC.md §4.9 suggests "a PNG where colors map
to biomes" as the map format. `sim` can't depend on LibGDX (SPEC.md §3.1), but `javax.imageio` is
part of the JDK's `java.desktop` module (already pulled in by the jlink config for the packaged
app), so it's legal here and needs no extra dependency. The image's own pixel dimensions become
the biome grid's resolution — deliberately decoupled from the algae grid's cell size, since a
hand-painted region map is naturally much coarser than a food-density grid.

**`EnvironmentConfig` defaults to one uniform biome and no map image, not the real painted map.**
The obvious default would point `mapImage` at `configs/maps/default.png` the way `configs/
default.json` actually does. But `SimConfig`/`World` are constructed bare (`new SimConfig()`) in
essentially every existing unit test, with no filesystem access expected — matching every other
config default (`AlgaeConfig`, `FishConfig`, ...). Requiring an image load by default would have
broken every one of those tests and made `sim`'s tests filesystem- and cwd-dependent, which is
exactly what `docs/ARCHITECTURE.md`'s determinism section says to avoid. `BiomeMap.uniform()`
exists specifically so "no environment configured" has a real, correct, zero-I/O code path rather
than a special case.

**Found and fixed a real bug: the desktop app crashed on `environment.mapImage`, headless didn't.**
`configs/default.json`'s `environment.mapImage` is a repo-root-relative path
(`configs/maps/default.png`), same convention as the main config file. Headless resolves that
correctly because its `run` task's working directory is set to the repo root (Milestone 1). The
desktop app crashed with `IIOException: Can't read input file!` on launch, because `lwjgl3`'s
`run` task's working directory is `assets/` (set for LibGDX's own internal-asset loading, not
something Milestone 5 could change) — `configs/maps/default.png` relative to `assets/` doesn't
exist. `World`/`BiomeMap` correctly have no cwd-search logic of their own (SPEC.md §3.1: `sim`
must not grow launcher-specific assumptions), so the fix is in `core`: `ConfigLocator` gained
`findProjectRoot()` (refactored out of its existing `find()`), and `FishSimApp.create()` now
rewrites `config.environment.mapImage` to an absolute path (resolved against the project root)
before constructing `World`. Caught by actually launching the desktop app and looking, not by the
test suite or a headless run — a reminder that "headless works" and "desktop works" are genuinely
different claims when the two launchers have different working directories.

**Barriers resolve collision with a full revert, not sliding.** A fish whose computed move would
enter an active barrier just doesn't move at all that tick (position and velocity reset to their
pre-move values), rather than sliding along the wall. Correct as long as a barrier is at least as
thick as one tick's worth of `maxSpeed * dt` movement — true for any reasonably-sized rock wall —
and much simpler than proper AABB slide resolution. If barriers ever need to be thin (a coral
frond, a thin mesh net) this will need revisiting.

**Temperature and current both act at the "obvious" location: `FishSystem.stepOneFish`, right
alongside the other steering forces and energy costs already there.** No new system or pass was
introduced — `current` is just another contribution to `ax`/`ay` before the acceleration clamp,
and the temperature penalty is computed and charged in the same block as basal metabolism and
movement cost. Keeps the "what does a fish's tick actually cost/do" logic in one place rather than
spreading environment effects across a separate `EnvironmentSystem`, which felt like premature
structure for two effects.

## Milestone 6

**No active hunting/chase steering (v1 predation is opportunistic, not pursuit).** Giving a
carnivorous fish a "seek prey" steering force (like the existing seek-food force) was considered,
but it creates a real correctness problem: the steering force would need to target the same prey
that gets attacked, computed from *pre-movement* positions in the main per-fish loop, while the
actual catch needs *post-movement* positions to be meaningful — keeping those two prey-selections
consistent across a tick (and across a possible swap-remove in between) adds real complexity for
a first version. Opportunistic predation (proximity + a detection/catch roll, no chase) sidesteps
all of that and still delivers every mechanic SPEC.md §4.8 asks for (attacks, camouflage, jaw vs.
armor/spines, toxicity). It's ecologically equivalent to a population of pure ambush hunters
(SPEC.md §5.3's "hunting style" gene, deferred) — a real, if narrower, predation model, not a
placeholder. Active pursuit is the natural next step if ambush predation isn't producing enough
selection pressure once observed at scale.

**Predation is a third pass with a two-stage kill (mark, then a dedicated cleanup pass), not
inline removal.** The main per-tick loop's backward iteration is only safe for *self*-removal (a
dying fish swaps with the current last-alive slot — see Milestone 2's note on this). A kill
removes a *different* fish than the one being processed, and that fish's index has no reliable
relationship to the attacker's; making that safe inline would need to reason about two
independent, simultaneously-changing indices instead of one. Simpler and provably correct
instead: `predate()` never calls `remove()` — a kill just sets the prey's energy to a negative
sentinel — and a cleanup pass afterward (identical in shape to the main loop's own death handling)
removes every negative-energy fish. By the time that pass runs, "who died" is fully decided and
frozen, so it's exactly as safe as any other self-removal pass.

**Cannibalism penalty uses genetic distance, not a species check.** SPEC.md §4.8 says cannibalism
"can be allowed but penalized." There's no species concept yet (Milestone 7), so
`GeneticDistance.distance()` (built in Milestone 3, unused until now) stands in: attacking
something within `cannibalismGeneticDistanceThreshold` of your own genome counts as cannibalism.
Imperfect — two individuals of genuinely different (future) species could be genetically close
by chance, and it uses equal gene weighting rather than SPEC.md §5.2's planned configurable
weights — but it's a real, principled proxy built from infrastructure that already existed,
rather than either skipping the penalty or inventing a throwaway species stand-in that Milestone 7
would just replace anyway.

**Corpses return to the *same* algae grid, not a separate detritus food type.** SPEC.md §4.2
describes detritus as its own thing ("corpses and waste decay into edible detritus and then into
nutrients that boost plant growth") — a two-stage pool with its own decay dynamics. Building that
distinctly would only pay off once something actually eats detritus *differently* from plant food
(a scavenging-preference gene, SPEC.md §5.3, not implemented) or once diet has more than one plant
food type to distinguish from. Until then, a second pool would just be plant food with extra
bookkeeping. `AlgaeGrid.add()` (capped at `maxEnergyPerCell`, so it can't violate conservation)
returns a dead fish's leftover value to its own grid instead. Revisit if/when scavenging becomes
its own mechanic.

**`WorldSelectionTest` needed retuning, and its direction flipped again — twice more, in fact,
before settling.** Milestone 6 gave every death (not just predation kills) a real energy return
to the algae grid (see above) — a genuine correctness improvement (SPEC.md §11's conservation
intent, more fully realized), but it meant `WorldSelectionTest`'s original scarcity tuning (from
Milestone 4) no longer produced a genuinely food-limited population: turnover-driven corpse
recycling was itself enough extra food input to let the population comfortably fill the
`maxPopulation` cap rather than being limited by external growth, which the test explicitly
guards against (`fish.count() < config.fish.maxPopulation`). Raising the cap to compensate ran
into Milestone 3's documented spatial-hash clustering slowdown at higher populations (a ~2 minute
run that was still climbing). The eventual fix: turn *down* `corpseReturnFraction` for this test
specifically (it isolates bodyLength/scarcity dynamics, not corpse-recycling dynamics) and
substantially lower algae abundance, keeping the population in the few-thousand range where
performance is fine. That lower abundance turned out to be scarce enough to flip the *direction*
of the result again: small bodies now win (see `docs/GENES.md`'s "What Milestone 4 changed"
section for the full mechanism). Also had to explicitly zero founder `dietPosition` and push
`fish.minCarnivoryToHunt` out of `dietPosition`'s reachable range, since the registry default
(0.15) now clears the hunting threshold (0.1) and predation was silently turning this into an
unrelated, much slower experiment. Every one of these was a real interaction between milestones'
mechanics discovered by actually running the test after each change, not something derivable by
inspection beforehand — which is the whole reason this test measures instead of asserts.

**`configs/seed-predators.json`'s first tuning made the founder population cannibalize itself to
near-extinction, so it was retuned.** The first attempt set `mouthSize: 1.1` — with every founder
sharing identical overrides (so identical mass), that let any founder eat any other founder, and
since they're all genetically near-identical, almost every such kill triggered the cannibalism
penalty (`docs/DECISIONS.md` above) but still succeeded and still removed a fish. A 200-founder
population fell to 9 within 3,000 ticks and to 1 by 30,000 — not a bug, a real (if bleak)
consequence of seeding a population of nothing but mutually-vulnerable predators with no
established prey base to draw from instead. Retuned to `mouthSize: 0.7` (below 1.0, so
same-mass founders categorically can't eat each other) — 200 founders settle to a much more
gradual decline (63 left at 30,000 ticks) instead of near-total collapse, a more useful
demonstration of predation actually running. Whether it reaches a stable equilibrium, keeps
declining, or a mutated lineage re-diversifies into a mixed predator/prey population is an open
question a longer run (or a future dedicated integration check, SPEC.md §11) would need to answer
— not verified here.

**Predation roughly halves headless throughput at the population cap.** A 15,000-tick default-
config run dropped from ~620 ticks/sec (Milestone 5) to ~285 (Milestone 6) once population fills
`fish.maxPopulation`, from `predate()`'s extra spatial-hash rebuild and per-hunting-fish
neighbor scan every tick (SPEC.md §4.8 requires this go through the spatial hash, same as any
other neighbor query — see SPEC.md §4.4). Still comfortably above the 30 ticks/sec real-time
target (SPEC.md §10), so not addressed now, but a natural target for Milestone 10's dedicated
performance pass alongside the Milestone 3 clustering issue it compounds.

## Milestone 7

**No asexual fallback when a sexual mate search fails.** The obvious "nicer" behavior would be:
if `findMate()` finds nobody suitable this tick, just clone-and-mutate instead of skipping the
reproduction attempt entirely. Deliberately not done — SPEC.md §5.3 frames the asexual/sexual
tradeoff as "asexual = fast, less variation" vs. sexual's cost being real but conditional; a
silent fallback would make `sexualReproductionTendency` free to lean all the way toward 1 with no
downside, since it could never actually fail to reproduce. The cost only shows up when mates are
genuinely scarce (spatially isolated, or genetically/hue-incompatible with everyone nearby), which
is exactly the condition SPEC.md §4.7 wants mate choice to create real evolutionary pressure
around.

**Mate preference is one-sided per initiator, not mutual consent.** `findMate()` only checks the
*searching* fish's own `matePreferenceHue`/`matePreferenceStrength` against candidates; it doesn't
also require the candidate to independently prefer the searcher back. True mutual mate choice
would need each candidate's own preference re-evaluated against the searcher, doubling the check
and raising a symmetry question (whose preference wins if they disagree, and does "no" from either
side veto the whole attempt, given `findMate()` already only returns one best candidate per
initiator?) that SPEC.md doesn't specify. One-sided initiator preference still delivers the
"critical for sympatric speciation" (SPEC.md §4.7) result — assortative mating still emerges,
since *every* fish that reproduces sexually applies this filter as an initiator sooner or later —
just with a simpler, unambiguous rule. Revisit if one-sidedness turns out to under-produce
speciation in practice.

**`SpeciesTracker`'s first implementation only clustered against species that existed *before*
the current reclustering pass**, via a `findMatchingSpecies` bound to a snapshot `existingCount`
taken at the start of `recluster()`. This broke the very first pass in the most visible way
possible: with zero pre-existing species, every single fish failed to match anything and founded
its own singleton species — a 100-fish uniform population produced 100 species instead of 1
(`SpeciesTrackerTest.oneUniformPopulationFormsOneSpecies` failed with `expected:<1> but
was:<100>`, and the two-cluster test similarly reported far more species than 2). Fixed by
switching the centroid/count accumulators from fixed-size arrays sized off the pre-pass snapshot
to growable `List<double[]>`/`List<Integer>`, and matching against `allSpecies.size()` live —
so a fish can match a species founded by an earlier fish in the *same* pass. This is the standard
behavior in NEAT-style speciation (new species become immediately available within the same
generation's assignment pass) and SPEC.md §11's explicit test ("two clearly separated gene
clusters are detected as two species") only passes with it.

**`WorldSelectionTest` broke again, for a genuinely new reason this time: RNG-sequence
sensitivity from a new gene, not a scarcity-tuning issue.** Adding `sexualReproductionTendency`
means every reproduction-eligible fish now consumes one extra `rng.nextDouble()` per tick (the
asexual/sexual coin flip) even when the registry default (0.5) or an explicitly-zeroed value
never actually triggers sexual behavior — the draw still happens, shifting every subsequent
random number in the simulation's single deterministic stream (SPEC.md §3.3) from that point on.
Over tens of thousands of ticks this compounds into a measurably different population trajectory,
even though nothing about the *intended* asexual-only behavior changed. Fixed by explicitly
zeroing `SEXUAL_REPRODUCTION_TENDENCY_INDEX` on both founder genotypes in the test (removing the
new draw from its critical path) and further reducing algae abundance
(`maxEnergyPerCell` 0.5→0.25, `growthRate` 0.01→0.005) to restore a clear, fast-converging
scarcity signal. This is now the second time a new RNG consumption point has silently perturbed
this test (see Milestone 6's entry above) — the lesson generalizes: *any* new
`rng.nextDouble()`/`nextGaussian()` call added anywhere in the per-tick path, even a 0%-probability
check that never "does" anything, is a determinism-affecting change to every long-running test,
not a no-op.

**`FishSystemReproductionTest` needed six separate fixes to isolate what it actually meant to
test**, all found by running it and reading the failure, not by inspection beforehand: (1) an
invented `FishConfig.reproductionEnergyThreshold` field that doesn't exist (it's a gene, not a
config value) — removed; (2) an `AlgaeConfig` passed into `step()` that didn't match the
`AlgaeGrid`'s own construction config, an inconsistency that could corrupt corpse-return math —
fixed by sharing one config object for both; (3)/(5) tests that didn't force every fish's
`sexualReproductionTendency`/`matePreferenceHue` explicitly, so registry defaults let a fish
independently self-clone or accept a mate the test meant to be rejected, confounding "no offspring
should result" assertions; (4) a mate-compatibility test whose two genotypes' `bodyLength` values
(0.6 vs. 2.0) computed to a genetic distance (≈0.157) that *exceeded*
`matingCompatibilityDistanceThreshold` (0.15) purely by accident of the registry now having 18
genes to average across, making "compatible" fish actually incompatible — narrowed to 0.8/1.6
(≈0.09); (6) the most subtle: `geneticallyIncompatibleFishDoNotInterbreed` kept losing a fish it
expected to survive, which turned out to be **predation silently active** in a test that never
intended to exercise it — the registry's `dietPosition` default (0.15) exceeds
`fish.minCarnivoryToHunt`'s default (0.1), so any reproduction-focused test that doesn't
explicitly disable hunting risks one fish quietly eating the other. Fixed by adding
`config.minCarnivoryToHunt = 2.0` (unreachable by any registry-default `dietPosition`) to the
test's shared config helper. The general lesson from both this and the `WorldSelectionTest` RNG
issue: a test written to isolate one mechanic (reproduction) can be silently confounded by an
*unrelated* mechanic (predation) that a later milestone turned on by default — worth an explicit
"what else is on by default" check whenever a new milestone's registry defaults change.

## Milestone 8

**Sprite cache keys exclude `bodyLength` and `bodyHue`; size and color are applied at draw time
instead.** The obvious first design bakes a fish's full look — size, color, shape — into one
cached texture per genome. That multiplies the cache by every distinct body length and hue in the
population, working against the whole point of caching ("a few hundred textures," not thousands).
Since size is just a uniform `SpriteBatch` scale and color just a tint, neither needs to be part of
the *shape* — only mouth/armor/spines/toxicity/metabolismRate (genes that change the silhouette
itself) are cache-key genes. This also means the same cached shape works correctly under all three
color overlay modes (SPEC.md §7.2) without a 3x cache multiplier for that either.

**`WorldSnapshot`/`World.restoreSnapshot()` is not a full deterministic checkpoint.** SPEC.md §7.4
asks for "snapshot/restore so an interesting moment can be replayed and recorded again," which
could be read as wanting bit-exact replay. That's not achievable with the current `Rng`:
`java.util.SplittableRandom` (SPEC.md §3.3's chosen RNG) exposes no public way to read or restore
its internal seed/state, so a restored world's *future* ticks will not reproduce the ticks that
followed the first time, even though the restored *moment itself* (fish positions/energy/genomes,
algae grid, tick count) is captured exactly. Restored fish also get fresh `fishId`s from
`FishPopulation`'s own counter rather than their original ones. Good enough for the stated purpose
— rewind to an interesting moment and let a *new* (different) continuation play out for a second
take — not for a debugging-grade exact replay. A true deterministic checkpoint would need either
switching `Rng` to a manually-implemented, state-readable PRNG or reflection into
`SplittableRandom`'s private fields; neither seemed worth it for a video-capture convenience
feature.

**This `WorldSnapshot` is not the "save/load" SPEC.md §11 asks for determinism to hold across.**
That requirement ("identical seed + config -> identical state hash after N ticks, including
across save/load") describes Milestone 10's own "Save/load" deliverable (SPEC.md §12 Milestone
10), a from-scratch persistence feature that would need to solve the exact RNG-state problem this
entry describes — it isn't satisfied by Milestone 8's `WorldSnapshot` and shouldn't be assumed to
be when Milestone 10 starts; that test is still unwritten and still open.

**"Trigger events" (SPEC.md §7.3 World controls) is two illustrative buttons (population cull,
algae bloom), not a scripted-event system.** SPEC.md's own examples of environmental events
(heatwaves, sustained algae blooms, mass migrations) are explicitly named under Milestone 10
("Save/load, events, and polish... environmental events"), a dedicated later pass. Building that
system now would duplicate work Milestone 10 is scoped to do properly (with save/load
interactions, scripted timing, etc.); two buttons that each do one immediate, real thing (kill a
random 10% of the population; refill every algae cell to its cap) satisfy the literal "trigger
events" ask from `WorldControlsPanel` today without it.

**Vision-cone and spatial-grid overlays scope down from what a literal reading of SPEC.md §7.2
might suggest.** "Vision cones" is drawn only for the currently *selected* fish (its hunt radius
and mate-search radius), not one cone per hunting-capable fish — at real population sizes (up to
`fish.maxPopulation`, default 5000) that many overlapping circles would be unreadable clutter, not
a useful debug aid. The spatial-grid overlay draws a plain grid at `fish.spatialCellSize` rather
than the live contents of `FishSystem`'s actual `SpatialHash` buckets, since exposing that
internal structure to `core` just for a debug line grid felt like the wrong direction to widen
`sim`'s public surface for a purely visual aid — the two produce visually identical grid lines
anyway, since `SpatialHash` is a uniform grid of exactly that cell size.

**Population graph's stacked area only stacks species alive *at each individual historical
sample*, not a continuous full-history band per species.** See `PopulationGraphChart`'s class doc
for the full reasoning — a fully continuous stacked area (bands that taper to zero exactly at
extinction and appear exactly at founding, staying visually present in between even through
samples where a *different* species dominates) is a substantially harder layout problem than
"which species were alive at this sample, stacked by id." The simplified version is still an
honest reading of "population per species over time" and the overlaid total-fish-count line makes
any discrepancy visible rather than silently wrong.

**Trait graph draws only the mean, not SPEC.md's "spread."** `PopulationHistory` records a
per-sample gene *mean* but not a standard deviation or min/max — adding that would mean tracking
a second float array (or two) per gene per sample, for a feature (variance-over-time) that isn't
used anywhere else yet. Deferred rather than half-implemented; a real spread band is a
straightforward follow-up once something needs it.

**UI interactivity (clicks, buttons, sliders, tabs) was verified by code review and confirming the
app launches without exceptions, not by live interactive testing.** The screen-capture tooling
available in this session risks capturing whatever else is on screen (see the Milestone 5/6
entries' Discord-DM incidents) and there's no safe way to drive mouse clicks at specific UI
elements without either that risk or a brittle coordinate-guessing script. Every panel's wiring
(button `ChangeListener`s, the `InputMultiplexer` ordering, the root table's `Touchable.
childrenOnly` fix that keeps clicks in the empty world-view area from being swallowed by the
full-screen root `Table`) was checked by reading the actual VisUI/scene2d API (via `javap` against
the real jar, not assumed from memory) and reasoning through the event flow, plus confirming the
packaged app starts cleanly and renders for 20+ seconds with no exceptions in its log. This is a
real gap in verification depth compared to `sim`'s milestones, which are fully covered by
automated tests — flagged explicitly rather than claimed as "tested."

## Milestone 9

**Every brain gate short-circuits on `mode == STEERING` before touching the brain, specifically to
avoid a fourth round of the RNG-sequence-sensitivity bug (Milestones 6-7).** `evaluateBrain` calls
`ensureBrain`, which can call `NeuralBrain.random(...)` — up to 269 `rng.nextDouble()` draws for
the default `hiddenLayerSize=12` — the first time a fish's brain is needed. If that were reachable
from the default (steering) code path even once, it would shift every subsequent random number in
the simulation's one deterministic stream, exactly like Milestone 7's `sexualReproductionTendency`
coin-flip did to `WorldSelectionTest` twice. Every one of the three gate sites
(`reproduce`/`predate`/`stepOneFish`) is written as `mode == STEERING ? unrestricted : evaluateBrain(...)[k] > threshold`
(or the `stepOneFish` equivalent, an `if (mode != STEERING)` block around the whole brain
computation) specifically so Java's short-circuit evaluation means the brain — and therefore the
RNG — is never touched at all when `mode` is the default. Confirmed empirically, not just by
inspection: the full pre-existing `sim:test` suite (110 tests, including every RNG-sequence-
sensitive selection/reproduction test) passed unmodified after this milestone landed.

**Schooling cohesion is a brand-new, neural-mode-only steering force, not an extension of Stage 1
steering.** SPEC.md §4.6 Stage 1 lists "school (cohesion/alignment/separation)" as steering
behaviors, but the codebase only ever implemented separation (Milestone 2) — no cohesion or
alignment force exists in `STEERING` mode, and retroactively adding one wasn't this milestone's
job (Milestone 9 is scoped to "neural brains," not "finish Stage 1"). But the brain's suggested
output list (SPEC.md §4.6) explicitly includes "schooling urge," and an output with nothing to
modulate would be dead weight the network could never learn anything useful with. The minimal
correct fix: add a cohesion force (pull toward the centroid of nearby same-species neighbors)
that exists *only* when a brain mode is active, scaled by that fish's own "schooling urge" output
— self-contained, doesn't touch `STEERING` mode's behavior or performance at all, and gives the
output something real to learn to use.

**A brain is evaluated fresh (up to three times per fish per tick) in `NEURAL`/`HYBRID` mode,
rather than computed once and cached across `stepOneFish`/`reproduce`/`predate`.** Caching by
array index doesn't work cleanly here: indices churn every tick via swap-remove, `reproduce()` and
`predate()` run on populations that already include *this tick's* newborns (which never went
through `stepOneFish` at all), and a cache keyed by `fishId` would need its own bookkeeping and
cleanup. Given the network is tiny (a few hundred multiply-adds) and brain mode is opt-in, three
independent evaluations — each with genuinely current inputs for that pass — is simpler and
provably correct rather than fast-but-fragile. `HYBRID` mode's food-direction input duplicates one
grid scan per tick as a result (once from `stepOneFish`'s own steering, once inside
`evaluateBrain`); left as-is rather than threading it through as a parameter, since the redundant
scan is cheap and the simpler, fully self-contained `evaluateBrain` signature was worth more.

**Brain weights are excluded from `GeneticDistance`, mate compatibility, and species clustering —
deliberately, not by oversight.** SPEC.md §5.2 scopes genetic distance "over registry genes," and
brain weights are explicitly *not* registry genes (SPEC.md §5.1's "separate variable-length
section"). Folding weight-vector distance into speciation would need its own weighting scheme
(how much should "personality" divergence count next to morphology?) that SPEC.md doesn't specify,
and would make species clustering directly depend on `brain.hiddenLayerSize` (a run-level config
choice, not a gene) in a way registry-based distance never has to think about. Left out; two fish
with identical registry genomes but very different evolved brains are, today, the same species and
fully compatible mates. Worth revisiting if it turns out to matter once brains are actually being
selected on for multiple generations.

**Founders get their brains lazily, not via special-cased logic in `World`'s constructor.**
`FishSystem.evaluateBrain` calls `ensureBrain`, which creates a random brain the first time any
fish's brain is `null` and needed — including every founder, on its very first `stepOneFish` call.
This meant `World`'s founder-spawning loop needed *zero* changes for Milestone 9: no new branch,
no new RNG consumption when `brain.mode == STEERING` (the loop is untouched), and — as a bonus —
this same lazy mechanism means a *live* `brain.mode` change mid-run (e.g. a future World Controls
UI toggle, Milestone 8's pattern) wouldn't crash on existing fish's `null` brains; they'd just get
one lazily on their next brain-gated decision. Not currently reachable from the UI (see
`docs/GENES.md`'s known-simplifications), but the engine-level safety was free to get right.

**A real bug, found only by actually running a headless brain-enabled config, not by the unit
suite: `evaluateBrain`'s neighbor loop crashed on a `NullPointerException` from a stale spatial-hash
index.** `stepOneFish`'s per-tick spatial hash is built once at the top of the tick and then read
by every fish's steering/separation/brain queries during the same backward-iterating pass that
also swap-removes dying fish. A fish dying mid-pass moves the *last* alive fish's data into the
dead slot and nulls out the vacated last slot's `genome`/`brain` (`FishPopulation.remove`) — so a
neighbor-buffer entry returned by that now-stale hash can point at an index that's since become a
"ghost": beyond the shrunk `fish.count()`, genome/brain explicitly null. The pre-existing
separation-force loop already had this same staleness (it's read every milestone since Milestone
2) but never crashed, because it only reads `x`/`y` (plain doubles, never nulled) — silently
slightly-stale data, not a null pointer. `evaluateBrain` reads `fish.genome(c)` for diet/mouth-size/
etc., which *is* nulled on a ghost slot, so it crashed the first time a brain-enabled headless run
actually let a fish die mid-tick (unit tests happened not to exercise a death inside a
multi-fish `stepOneFish` pass with brains active). Fixed with a `c >= fish.count()` guard in both
`evaluateBrain` and `schoolingCohesion`'s neighbor loops (the sim:test suite alone didn't catch this
— see SPEC.md §11's own two-tier testing structure, "Unit tests" plus "Integration checks via the
headless runner," which is exactly the layer that caught it here).

**Brain-mode headless throughput lands right at, not comfortably above, SPEC.md §10's 30
ticks/sec real-time target.** A 5,000-tick `HYBRID`-mode run at the default population cap
measured ~27 ticks/sec; `NEURAL` mode measured ~30. Steering mode measures 150+ ticks/sec at
similar populations (see Milestones 6-7's entries). The gap is the extra `brain.senseRadius`
spatial query `evaluateBrain` runs per brain-gated decision (up to three per fish per tick — see
above) on top of the per-tick allocation of small `float[]` input/hidden/output arrays, neither of
which the steering-only path pays at all. This is an opt-in feature with a clearly documented cost,
not a regression to the default path (steering mode's throughput is untouched), but a real
candidate for Milestone 10's dedicated performance pass if brain mode sees heavier use — likely
targets are pooling the per-evaluation arrays and merging the up-to-three-per-tick spatial queries
into one, mirroring the separation-query reuse pattern already used elsewhere.

**A crossover-of-identical-brains unit test needed a floating-point delta, not exact equality.**
`NeuralBrainTest.crossoverOfIdenticalBrainsReturnsTheSameOutputs` initially asserted
`assertArrayEquals(brain.evaluate(inputs), child.evaluate(inputs))` with no delta, on the
(mathematically true) assumption that blending an array with itself (`w*x + (1-w)*x`) returns
exactly `x`. It doesn't, bit-for-bit: `0.25324586f` vs `0.2532458f` — floating-point multiplication
and addition aren't exactly associative/distributive, so the blend's rounding differs from the
identity's. Fixed with a `1e-5f` delta. Same category of lesson as `Genome`'s own crossover tests
already knew to apply.
