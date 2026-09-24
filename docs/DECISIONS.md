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

## Milestone 10

**Replaced `SplittableRandom` with a hand-implemented SplitMix64, specifically to unblock
SPEC.md §9's save/load requirement.** SPEC.md §11 requires "identical seed + config -> identical
state hash after N ticks, including across save/load" — not achievable at all with
`SplittableRandom`, which exposes no public way to read or restore its internal state (Milestone
8/9's `WorldSnapshot` explicitly punted on this for exactly that reason). The replacement reuses
`World.mix()`'s existing SplitMix64 finalizer constants rather than inventing a new algorithm,
and — critically, since this is the single highest-blast-radius change possible in this codebase,
touching every RNG draw in every subsystem — every call site's method signatures were kept
byte-for-byte identical (`nextInt`, `nextDouble`, `nextGaussian`, `split`, ...), so zero production
call sites needed to change. Verified empirically before proceeding further: the full pre-existing
`sim:test` suite (124 tests at the time, including `WorldSelectionTest`'s statistical
large-bodies-win result, which a different RNG algorithm *could* plausibly have flipped) passed
unmodified on the first run after the swap.

**`Rng.split()` reseeds a child from one raw draw of the parent stream, not `SplittableRandom`'s
own per-stream-gamma technique.** The "real" SplitMix64 splitting algorithm (as `SplittableRandom`
implements it) gives each split stream its own odd increment constant (`gamma`), guaranteeing two
streams trace entirely different orbits through the 64-bit state space. This implementation's
`split()` instead gives the child a fresh starting *seed* but the *same* fixed increment as every
other stream — simpler to implement correctly, at the cost of a theoretical (not practical)
overlap risk: two streams sharing an increment could in principle visit the same state at some
point within the shared 2^64-period sequence. For any realistic run (drawing on the order of
10^8-10^9 values per stream), the collision probability is around 10^-11 — negligible next to
everything else already limiting this simulation's precision (floating point, tuning constants
chosen by feel). Accepted as a pragmatic simplification for a non-cryptographic simulation RNG,
not treated as a latent correctness bug.

**Save/load's determinism test failed on the first attempt — a genuine bug, not a tooling issue —
because `wanderAngle` (each fish's persistent steering heading) was missing from the saved fish
record.** Every *point-in-time* check (positions, energy, species, algae totals immediately after
a save/load round-trip) passed on the first try, which made the actual failure — comparing
`stateHash()` after 150 *more* ticks post-load against never having saved at all — initially
puzzling: if the saved values were all correct, why would the future diverge? The answer:
`stepOneFish` computes each tick's wander force from `fish.wanderAngle(i) + noise`, so a wrong
*starting* angle after restore (silently defaulted to `0` by `spawn()`) propagates into every future
tick's movement, energy, and hence `stateHash` fold — even though the RNG sequence itself was
already being restored correctly (same number of `nextGaussian()` draws either way; the *use* of
the result differed, not the count). Fixed by adding `wanderAngle` to `WorldSave.FishRecord`
(and, while already touching this exact class of bug, backfilled the same missing field into
Milestone 8's `WorldSnapshot.FishRecord` too — a smaller, quieter version of the identical gap,
consistent with that feature's already-documented "not full fidelity" scope, but a one-line fix
worth taking for free once found). The general lesson, on top of the RNG-sequence-sensitivity
lessons from Milestones 6/7/9: full-fidelity state capture needs to ask not just "does the RNG
replay identically" but "does *every* piece of per-entity persistent state that future ticks read
get restored," and the only reliable way to find a gap is exactly what SPEC.md §11 asks for — a
test that continues simulating *after* the restore and compares final results, not just the
restored snapshot itself.

**A disaster destroys fish/algae energy in its region outright rather than routing it to
detritus.** Every other death path in this codebase (starvation, old age, predation) returns some
fraction of the dying fish's value to the algae grid as corpse/detritus (SPEC.md §4.2). A disaster
deliberately doesn't: "a disaster that wipes a region" (SPEC.md §4.9) is meant to read as a sudden,
dramatic loss, and routing its energy back into the very cells it just wiped would undercut that —
also simpler to implement (`AlgaeGrid.setEnergyAt(..., 0)`, the same escape hatch `WorldSnapshot`/
`WorldSave` restore already use, rather than needing disasters to know about `corpseReturnFraction`
and the rest of the detritus-return formula). Still consistent with SPEC.md §11's "no energy
created from nothing" — destroying energy is always allowed; only creating it isn't.

**The profiler adds zero parameters to `FishSystem.step()`/`World.step()` — both already have
long, frequently-changing signatures (Milestone 9 added `BrainConfig`+`tick` there, touching 23
existing test call sites).** `FishSystem` instead gets a second constructor overload taking a
`TickProfiler`, with the original single-`FishConfig` constructor delegating to it with a
fresh instance — every pre-Milestone-10 `new FishSystem(...)` call site (23 of them, across
`World` and four test files) kept compiling and behaving identically without modification. `World`
constructs one `TickProfiler`, passes it into `FishSystem`'s constructor once, and both classes
record their own phases into the same shared instance. Chosen specifically to avoid a fourth round
of touching the same ~20 call sites this milestone alone already threatened (RNG swap, save/load,
events, and the profiler all landed in the same pass) — a deliberate case of designing the
lowest-churn integration point rather than the most "natural" one (a `step()` parameter would have
been more discoverable, but at a real, avoidable cost).

**The profiler overlay is a text readout (`core`'s HUD, toggled with F6), not a graphical bar
chart.** Same reasoning as Milestone 8's UI-verification entry: this session's screen-capture
tooling risks capturing unrelated windows, so building a fancier graphical widget that can't be
visually verified wasn't worth the extra `ChartWidget` subclass it would need. A monospaced list of
`phase: X.XXXms` lines, drawn with the same `BitmapFont` the rest of the HUD already uses, is fully
adequate for "showing time spent" (SPEC.md §10's literal ask) and — unlike a bar chart whose scale
would need tuning — never needs recalibrating as timings change across milestones.

**The profiler immediately found a real, severe cost, and fixing it was a dramatic, measured win —
not a speculative "future work" item.** A 20,000-tick headless run at population cap (~4,724 fish)
showed `predation` costing 168ms/tick — ~87% of the entire per-tick budget, and consistent with
(but far worse than) Milestone 3's already-documented "dense fish clustering degrades spatial-hash
query performance" concern, which specifically named "capping candidates considered per query" as
an option worth trying "for Milestone 10's dedicated performance pass." With actual numbers in
hand instead of a hunch, that's exactly what got built: `fish.maxHuntCandidatesPerAttempt`
(default `24`) caps how many candidates `attemptAttack`'s post-query loop examines for detection
chance, even when the spatial-hash query itself returns far more. A follow-up 10,000-tick run at a
comparable population (4,175 fish) measured `predation` at **2.5ms/tick** — a ~67x reduction —
and overall throughput went from 12 to **538 ticks/sec**. `WorldDeterminismTest`/`WorldSaveTest`
still pass (the cap is deterministic — same candidates examined for the same population state
every time, no RNG involved in *which* candidates get dropped, only in whether the examined ones
succeed) and the full `sim:test` suite passed unmodified, since every existing predation test uses
population counts far below any reasonable cap value.

*Why this worked better than expected*: the cap doesn't reduce `SpatialHash.queryRadius`'s own
bucket-traversal cost (deliberately left untouched — SPEC.md §11 requires it stay "exactly the
same results as a brute-force check," a guarantee not worth risking for this fix, see below) — only
the *post-query* processing. The scale of the win suggests `detectionChance`'s per-candidate cost
(a `BiomeMap` lookup plus hue-distance math, called once per candidate in the unfiltered list) was
the actual dominant cost, not the query's own distance-filtering loop — worth confirming with
finer-grained profiling if this is revisited, but not necessary to capture the win here.

*Candidates are examined in spatial-hash traversal order, not sorted by distance/detectability* —
a hunting fish in a dense cluster might not find the single most detectable prey in range, only
*a* detectable one among the first `maxHuntCandidatesPerAttempt` examined. An accepted, documented
tradeoff (SPEC.md §13: "prefer simple, readable solutions"), not a silent behavior change — see
`FishConfig.maxHuntCandidatesPerAttempt`'s own doc comment.

**`SpatialHash.queryRadius` itself was deliberately left unmodified, even though its own
bucket-traversal cost is still uncapped.** SPEC.md §11 requires "spatial hash queries return
exactly the same results as a brute-force check on random data" as a tested invariant
(`SpatialHashTest`), and `queryRadius` is shared by *every* spatial query in the system —
separation, predation, mate search, brain inputs, schooling cohesion — not just predation. Adding
an early-exit cap there would change that shared contract for all of them at once, in ways this
pass didn't have time to reason through and test individually (e.g. capped separation would become
order-dependent in dense clusters, weakening the "soft personal space" force unevenly). Capping
only `attemptAttack`'s own post-query loop — predation-specific, not touching the shared primitive
— was the properly-scoped fix; still a real 67x win despite being the more conservative choice.

**Other known perf debt (Milestone 9's brain-mode per-evaluation `float[]` allocations, and
whether `SpatialHash`'s own bucket-scan cost is still significant now that predation's downstream
cost is fixed) stays open** — the profiler is now in place to point at it precisely whenever it's
tackled, rather than needing to be re-built from scratch.

## Milestone 11

**Milestone 11 is SPEC.md's own "open-ended expansion" — chosen focus: fill the "school
(cohesion/alignment/separation)" gap SPEC.md §4.6 Stage 1 named from the start.** SPEC.md §5.3
lists dozens of possible genes/senses/mechanics with no prescribed order ("Claude Code should add,
merge, or remove genes when it improves the simulation"). Rather than a scattershot pass across
many of them, this milestone picked one coherent, already-precisely-scoped gap: separation has
existed since Milestone 2, but cohesion/alignment — named in the *same* SPEC.md sentence — never
did outside a Milestone 9 brain-only stand-in. Closing that specific, long-flagged gap felt like a
better use of one focused pass than a thin scattering across several unrelated §5.3 ideas at once,
consistent with every other milestone's "do one thing well, verify it" pattern.

**Both new genes default to `0`, specifically to avoid repeating Milestone 7's registry-growth
regression.** Milestone 7 found that adding a gene with a non-zero, scenario-dependent default
(`sexualReproductionTendency`) shifted `GeneticDistance` enough to break existing mate-
compatibility test thresholds tuned before the registry grew — three separate re-tunings were
needed. A gene that defaults to the *same* value for every genome that doesn't explicitly override
it contributes exactly `0` to pairwise distance between such genomes, so growing the registry by
two more dimensions couldn't silently move any existing threshold-based assertion. Verified, not
assumed: the full pre-existing `sim:test` suite passed unmodified the first time after registering
both genes — no re-tuning needed, a genuinely different outcome from Milestone 7's, attributable
specifically to this default choice.

**Schooling force computation is gated behind a non-zero gene value, not computed unconditionally
and multiplied by zero.** The simpler-looking alternative — always run the wider-radius spatial
query and let a `0` gene value zero out its contribution — would mean *every* fish pays the query
cost every tick regardless of whether schooling ever evolves, permanently widening the per-tick
query set for a feature most populations won't use for a long time, if ever. Given Milestone 10's
`predate()` performance pass had *just* demonstrated how expensive an unconditional wide-radius
query can become at population scale, gating behind `cohesionGene > 0 || alignmentGene > 0` was
the obvious, low-risk choice: cost scales with *adoption* of the behavior, not blanket-applied.

**The shared `schoolingVectors` helper (refactored from Milestone 9's HYBRID-only
`schoolingCohesion`) computes both cohesion and alignment in one query, even though the brain's
HYBRID call site only uses the cohesion half.** The alternative — two separate single-purpose
methods — would mean either two spatial queries per HYBRID fish (one wasted, since the alignment
half would go uncomputed-but-paid-for anyway if structured as "always compute both") or genuinely
duplicated query/loop code between the gene-driven and brain-driven paths. One method, one query,
each caller reading only the two doubles it needs, was strictly better on both counts.

**Both verification tests failed on the first run, for two different, genuinely useful reasons —
not the mechanism itself being wrong.** `highCohesionGenePullsAFishTowardASameSpeciesGroup`'s
first version placed a lone fish with `schoolingCohesion=1` 300 units from a default-gened group
and used `SpeciesTracker.maybeRecluster` to assign species before stepping. Both attempts reported
zero movement ("with=300.0 without=300.0"). First cause: the lone fish's cohesion gene differing
from the group's default by the gene's *full range* (0 to 1, one gene out of 20) was, by itself,
enough genetic distance to clear the default species-clustering threshold (`0.15`) and put the
lone fish in a *different* species than the group it should have been pulled toward —
`schoolingVectors`'s same-species filter then correctly excluded every candidate, returning no
force at all. This is the same "registry-size-affects-distance-thresholds" phenomenon Milestone
7 hit, showing up here as a *test-harness* bug (using automatic species clustering when the test
only needed everyone in one species) rather than a `sim`-behavior bug — fixed by calling
`FishPopulation.setSpeciesId` directly instead of running the clustering algorithm at all, since
species identity wasn't what this test was exercising. Second cause, found immediately after
fixing the first: `fishConfig.schoolingRadius` (200) was smaller than the deliberately-large
300-unit starting gap between the lone fish and the group, so even with matching species ids the
neighbor query returned nothing — the lone fish genuinely couldn't sense the group from where it
started. Fixed by widening the radius past the starting distance. Same broader lesson as
Milestone 10's `wanderAngle` bug: a test that only checks the *final* assertion without reasoning
through every precondition a new mechanic depends on (species membership, sensing range) will
report "nothing happened" in a way that looks like a mechanism failure but is actually a scenario
that never gave the mechanism a chance to fire — worth checking "did the gate even open" before
concluding "the force is wrong."

## Milestone 12

**`maturityAge` defaults to `0`, and that default was load-bearing, not just "consistent with the
pattern," verified against a concrete risk before landing.** Unlike the schooling genes (which
default to `0` mainly to protect `GeneticDistance` thresholds), this gene's default had a *second*,
more direct risk: `FishSystem.reproduce()` now gates on `age >= maturityAge`, and every existing
reproduction test in `sim:test` runs its fish for only 150-200 ticks. A "typical-looking" nonzero
default (a few hundred ticks, which would have looked reasonable written in isolation) would have
silently made every one of those tests' fish infertile for the entire test window, breaking them
all — not a hypothetical, an almost-certain outcome given the timing budgets `FishSystemReproductionTest`
and friends already use. `0` was the only default that couldn't do that, since `age >= 0` is always
true. Confirmed, not assumed: the full suite passed unmodified on the very first run after adding
the gene and its reproduce()-gate together.

**The "weaker parents" cost is modeled directly (a permanent, `maturityAge`-scaled metabolic tax),
not left to emerge from existing mechanics, because there's nothing for it to emerge from.**
Every other Milestone 4+ gene tradeoff this project has built (`bodyLength`, `metabolismRate`,
`schoolingCohesion`) either already had a natural mechanical cost to hook into or could plausibly
emerge from the existing food economy once measured. `maturityAge` doesn't have that option:
SPEC.md §5.3's stated cost ("early = more generations, weaker parents") only makes literal sense
in a simulation where body size/strength grows with age, and this one fixes `bodyLength`/mass at
birth (see `docs/GENES.md`'s known simplifications) — there is no "weaker" for early maturity to
produce on its own. Modeling the cost explicitly (a permanent tax, `maturityAgeCostCoefficient /
(maturityAge + maturityAgeCostFloor)`, paid for the fish's *entire* life, not just before
maturity) was the honest choice given that gap, not a shortcut: an r/K-selection-style "fast
development has an ongoing physiological cost" framing that's at least mechanically legible, even
though it's asserted rather than measured the way `WorldSelectionTest` prefers. Worth replacing
with something emergent if/when a real growth model exists to hang it on.

**The cost floor (`maturityAgeCostFloor = 50`) exists specifically to keep the tax formula defined
at the gene's own default value.** `maturityAgeCostCoefficient / maturityAge` alone divides by
zero exactly at `maturityAge = 0` — the default every existing fish starts at. Adding a floor
before dividing (`coefficient / (maturityAge + floor)`) keeps the formula defined everywhere in
the gene's `[0, 3000]` range while preserving the intended inverse relationship (low `maturityAge`
= high tax, high `maturityAge` = low tax) — chosen over clamping `maturityAge` away from exactly
`0` in the registry, which would have meant giving up the "default matches pre-existing behavior
exactly" property the whole default-value decision above depends on.

## Milestone 13

**`visionRange` defaults to `1.0`, not `0`, breaking from the pattern every not-yet-evolved gene
in this codebase has used since `dietPosition`.** `schoolingCohesion`, `schoolingAlignment`,
`toxicity`, `armor`, and `spines` all default to `0` because `0` is a coherent "hasn't evolved
this yet" state for each of them — no schooling pull, no toxin, no armor is a perfectly normal
fish. Vision doesn't have that option: a multiplier of `0` on the food-sensing radius would make
every fish in the population blind from tick one, not merely unevolved into a new ability, which
would have been a much larger and less honest default-value regression than any prior gene risked.
`1.0` was chosen instead specifically because it's a neutral multiplier that reproduces the exact
fixed `config.senseRadius`-derived cell search every fish already used before this gene existed —
verified the same way Milestone 12's default was: the full `sim:test` suite passed unmodified on
the first run, with zero re-tuning of any existing food-seeking test.

**The energy cost is one-sided (`max(0, visionRange - 1.0)`), not applied across the gene's whole
range.** SPEC.md §5.3 describes vision range's tradeoff as a plain "energy cost," not a two-sided
tradeoff the way most other genes here work (`bodyLength`'s bigger-mouth upside vs. higher
metabolism, `metabolismRate`'s faster-swimming upside vs. higher basal cost). Taxing the entire
`[0.4, 2.5]` range — including values below the `1.0` default — would have meant a fish sitting
exactly at the neutral default (every fish, until vision evolves) pays a nonzero tax for a
capability it isn't even using beyond what it always had, which is exactly the kind of "penalized
just for existing" default this project's `maturityAge`/schooling work went out of its way to
avoid. Taxing only the excess above `1.0` keeps the default free (matching the zero-behavior-change
property above) while still giving evolving *past* it a real, measured cost — confirmed directly by
`FishSystemVisionTest.belowDefaultVisionRangeCostsNothingExtra`, which asserts a below-default gene
value costs identically to sitting exactly at the default, not less.

**The gene only scales the STEERING/HYBRID food-seeking cell search, not `brainConfig.senseRadius`,
`mateSearchRadius`, or `huntRadius`.** All four are conceptually "how far can this fish sense
something," but they're four separate, independently-tunable `FishConfig`/`BrainConfig` fields
serving different subsystems (steering food-search, the NEURAL brain's own shared sensing radius,
mate search, predation). Folding all of them into one gene's effect would have been a much larger,
riskier change touching `evaluateBrain`, `reproduce()`, and `predate()` simultaneously — instead of
verifying one clean effect against the full test suite the way every milestone this session has,
it would have meant reasoning about four at once. Narrower scope now, with field of view / lateral
line / smell (SPEC.md §5.3's other Senses-category ideas) left as the natural place to eventually
cover the other sensing pathways, each with its own gene rather than one gene silently absorbing
everything "sense-shaped."

## Milestone 14

**`fleeDistance` reuses `evaluateBrain`'s exact threat predicate instead of inventing a new
definition of "danger."** `evaluateBrain` (NEURAL mode) already decides what counts as a threat to
a given fish — `candidateDiet >= minCarnivoryToHunt` and `selfMass <= theirMouthMass` — for its own
threat sensory input. The new `nearestThreat` helper backing STEERING/HYBRID mode's flee behavior
uses the identical two checks, so a fish's neural brain and its steering system can never disagree
about what's dangerous depending on which mode happens to be active. The alternative — a separate,
independently-tuned "is this scary" definition for STEERING mode — would have made mode-switching
change what a fish perceives as dangerous, not just how it reacts to that danger.

**The "too early wastes feeding time" cost (SPEC.md §5.3) is structural (fleeing and food-seeking
are mutually exclusive within a tick), not an additive tax the way `maturityAge`/`visionRange`
model their costs.** Those two genes don't have a natural mechanical interaction to hook into (see
their own Milestone 12/13 entries above), so a direct energy tax was the honest choice. `fleeDistance`
is different: it already collides with an existing mechanic (`stepOneFish`'s food-seeking branch)
by construction — a fish can't simultaneously swim toward food and away from a threat using the
same one steering pass in this codebase's current design. Rather than layering an artificial tax on
top of a real structural conflict that already exists, the conflict itself *is* the cost, measured
the same way `schoolingCohesion`/`schoolingAlignment`'s "competition for food" cost is: something
that falls out of the existing food economy rather than being asserted with a coefficient.

**A pre-existing test broke purely from the registry growing to 23 genes — not from any bug in
`fleeDistance` itself — and the fix was to the test, not the gene or the distance formula.**
`SpeciesTrackerTest.newSpeciesRecordsTheFoundingFishsBirthSpeciesAsItsParent` diverged a test fish
on a single gene (`bodyLength` at its max) with a margin against `compatibilityThreshold` (`0.15`)
of about `0.1523` — under 2% headroom — because `GeneticDistance.distance` normalizes by
`registry.size()` (`sqrt(sum / registry.size())`, see `GeneticDistance.java`): every gene added to
the registry, regardless of that gene's own default value or what it does, slightly shrinks the
normalized distance contributed by any single already-fixed gene difference. Registry size going
from 22 to 23 pulled that test's margin to `~0.1489`, just under threshold, and the test failed —
verified by hand-computing both values, not guessed. This is the identical structural issue
Milestone 7 first hit and fixed by re-tuning thresholds; it will keep recurring roughly every time
a new gene is added, by design, since range-normalized-per-gene-count distance is what makes
`compatibilityThreshold` mean roughly the same thing regardless of how many genes exist. The fix
here diverges the test fish on two widely-ranged genes (`bodyLength` and `maturityAge`) instead of
one, pushing the margin from under 2% to comfortably large enough to absorb several more
registry-growing milestones before needing another look — a `genomeWithTwo` test helper added
specifically so future tests needing a "definitely different species" fixture don't reach for the
same fragile single-gene pattern again.

## Milestone 15

**`aggression` defaults to `0.7`, a genuine mid-range value, breaking from this session's more
recent pattern of picking a default that guarantees zero behavior change.** `schoolingCohesion`/
`Alignment` (Milestone 11), `visionRange` (Milestone 13), and `fleeDistance` (Milestone 14) all
specifically chose a default that reproduced pre-existing behavior exactly, because each had a
natural "neutral" point to anchor to (no pull, `1.0x` a fixed radius, never fleeing). Aggression
doesn't have one: SPEC.md §5.3 frames its cost ("energy spent, injury risk") as something *high*
aggression pays, so defaulting to `1.0` (matching the old always-attack behavior, mirroring
`visionRange`'s `1.0`) would have meant the gene's cost applies in the wrong direction relative to
its own default — every fish would already be paying the maximum cost for free before ever
"evolving" anything. Defaulting to `0` would have been zero-regression in the RNG-draw sense but
would have broken predation outright (no predator ever attacks by default). `0.7` accepts a real,
measured behavior change instead — the same kind of default `dietPosition`/`matePreferenceHue`/
`jawStrength` used from Milestone 4 onward, before this session's later milestones' zero-default
pattern became the norm for newly-added genes with an available neutral point.

**The aggression roll is an unconditional new RNG draw on the default path, for every diet-eligible
fish, every tick — deliberately, not overlooked.** Every other gene added this session was designed
to consume zero new RNG draws when left at its default value, specifically to avoid reshuffling
the deterministic sequence for populations that haven't evolved the new trait. Aggression can't do
that and still mean what SPEC says it means: "likelihood to attack" is inherently probabilistic, so
representing it at all requires an RNG draw regardless of the gene's value. This was accepted as
the honest cost of implementing the gene faithfully, verified (not assumed) by running the full
`sim:test` suite and fixing what broke, the same "measure, don't assume" discipline the RNG-swap
(Milestone 10) and predation-cap fix (Milestone 10) both used.

**Four existing tests broke from the new default, all for the identical reason, and all fixed the
identical way.** `FishSystemPredationTest`'s three failures and `FishSystemBrainTest`'s one all
spawned a predator with an otherwise-tuned-for-certainty genome (guaranteed detection, guaranteed
catch) and a short, deterministic scenario that implicitly assumed the attack attempt itself was
also guaranteed — true before this milestone, no longer true at `aggression`'s new `0.7` default.
None of the four were testing aggression itself (catch mechanics, the hunt-candidate cap, toxicity
damage, and the NEURAL brain's own `attackGateThreshold` respectively), so the fix was to pin
`AGGRESSION_INDEX = 1f` on each test's predator genome — most of them already funneled through one
shared `apexPredatorGenome()` helper in `FishSystemPredationTest`, so three of the four failures
were fixed with a single one-line addition to that helper.

**The two new costs (`attackAttemptEnergyCost`, `failedAttackInjuryCost`) are charged inside
`attemptAttack` itself, not gated by the `aggression` gene's value.** Aggression's own tradeoff
comes from *how often* a fish attempts an attack (the gate in `predate()`), not from a
gene-scaled cost per attempt — every predator, regardless of its own aggression value, pays the
same cost for the same lunge, the same way every predator already pays the same `toxicityDamage`
for eating the same toxic prey regardless of its own genome. A more aggressive fish simply reaches
this cost more often, which is enough on its own to create the SPEC-described tradeoff without
needing a second layer of gene-scaling on the cost itself.

## Milestone 16

**`fatStorageCapacity` reuses `visionRange`'s "multiplier + one-sided tax" shape rather than being
an absolute energy value, to resolve the same structural tension `visionRange`'s own design hit.**
An energy cap needs to sit far above anything a default population could plausibly accumulate
(`baseFatStorageCapacity = 1000`, checked against the full test suite's fish and the headless run's
own reported average energy-per-fish, both far below it) so the cap itself never clips existing
behavior. But a cost computed directly off that same far-above-baseline absolute number would have
been substantial even at the gene's own default — the identical problem a hard-coded high default
for `visionRange`'s multiplier would have created if its cost hadn't been designed as one-sided.
The fix is the same one already proven there: a neutral `1.0` multiplier (cap = baseline, no-op)
combined with a tax that only applies above `1.0` (so the default is genuinely free, not just
"free in practice because nothing reaches it").

**This is the simulation's first energy cap of any kind — before this milestone, energy was
completely unbounded.** Clamping only in `stepOneFish` (the per-tick update) would have missed a
real accumulation path: `resolveKill`'s predation gain can add a large lump of energy in one step,
independent of the per-tick clamp's own timing. Both sites clamp to the same
`baseFatStorageCapacity * fatStorageCapacity` value, so a kill that would overfill a predator's
reserve wastes the excess the same way an ordinary tick's algae-eating does, rather than only
being caught the *next* tick after already being recorded.

**Excess energy from overfilling the cap is discarded, not returned to the environment as
detritus.** Every other "energy destroyed" case in this codebase (a fish's own death, digestion
inefficiency, cannibalism penalty) explicitly routes the lost value back to the local algae cell
via `corpseReturnFraction` — conservation matters here (see this file's earlier entries on corpses/
detritus). Overflow from a full fat-storage cap is different: nothing died and no food was
"wasted" in the sense of being dropped on the ground — the fish simply couldn't physically hold any
more of what it ate, the same way real digestion doesn't recover 100% of an overfull meal.
Modeling it as pure loss (not redirected anywhere) keeps the mechanic simple and matches the
gene's own framing: capacity is a hard ceiling, not a leaky one.

## Milestone 17

**`preySizePreference` reuses `preyColorPreference`'s exact mechanism (an additive `detectionChance`
term scored by closeness to a preferred value) rather than inventing a new one.** The two genes are
structurally identical — a predator's "search image" tuned to one axis of a candidate's appearance
— so `detectionChance` gained a second scored axis (relative size alongside hue) instead of a
parallel, differently-shaped code path. This also means it inherits `preyColorPreference`'s already
-established default philosophy directly: `0.5` (no particular bias) is a genuine mid-range value,
not a zero-regression one, matching how `preyColorPreference` (`0.55`) and `matePreferenceHue`
(`0.55`) were defaulted back in Milestone 4-7, before this session's later milestones' zero-default
pattern became the norm for new Behavior/Senses genes with an available neutral point to anchor to.

**Unlike `aggression`, this change needed no existing test fixes.** Both changed a formula
unconditionally at the gene's default rather than gating behind a zero/neutral value, and both were
verified the same way (run the full suite, see what breaks). `aggression`'s change touched *every*
diet-eligible fish's *whether it attacks at all* — a binary gate that four existing deterministic
tests implicitly depended on being always-true. `preySizePreference`'s change only shifts *which of
several candidates* gets picked when more than one is in range and detectable; no existing test
happened to depend on that specific tie-break, so none broke. This wasn't foreseeable in advance —
confirmed by actually running the suite, not assumed from the shape of the change.

## Milestone 18

**`preferredDepth`'s steering pull always runs, unlike every other Stage-1 gene force this session
added (`schoolingCohesion`/`Alignment`, `fleeDistance`).** Those all gate behind a non-zero gene
value specifically because `0` is a coherent "hasn't evolved this yet" state for each — no pull, no
fleeing. Depth doesn't have that option: every fish exists at *some* depth and a preference for
`0.5` (mid-water) is just as much a real preference as `0` or `1`, the same way `optimalTemperature`
has no "off" value either (every fish already has some temperature it prefers, defaulting to `15`,
not gated behind anything). Gating this pull behind a second "depth preference strength" gene was
considered and rejected as unnecessary complexity — SPEC.md §5.3 lists "preferred depth" as one
gene, not two, and there was no fragile existing test at risk here the way `maturityAge`'s zero
default was load-bearing, so a plain always-on pull with a genuine mid-range default (matching
`preySizePreference`'s precedent) was the simpler, equally-safe choice — confirmed by the full test
suite passing unmodified.

**The cost is deliberately structural/emergent, not a coefficient, because SPEC.md §5.3 explicitly
says so ("environment-dependent") in a way most other gene costs this session don't.** Every other
recent addition either used a direct tax (`maturityAge`, `visionRange`, `fatStorageCapacity`) or an
emergent opportunity cost tied to a *specific* existing mechanic (`fleeDistance` vs. food-seeking,
`schoolingCohesion` vs. local food competition). `preferredDepth`'s cost isn't tied to one specific
mechanic — it's tied to *whichever* of temperature/food/anything else varies by depth in the
current world, which could be nothing at all in a uniform-biome world (see `EnvironmentConfig`'s
single-biome default) or something significant in a biome-mapped one. Writing an explicit tax
would have meant inventing a cost that doesn't track what "environment-dependent" actually means;
leaving it to fall out of `Environment.temperatureAt`'s depth gradient and whatever biome variation
exists keeps the gene honest about being contextual rather than universally costly.

## Milestone 19

**`territoriality` reinterprets "defends a home area" as "defends immediate personal space" rather
than implementing a literal remembered birth location, specifically to avoid repeating a bug this
session already hit once.** A persisted "home" would have meant a new per-fish field threaded
through `FishPopulation` (its array, constructor, `spawn`, swap-remove in `remove`, and
`ensureCapacity`'s growth) *and* both save/load DTOs (`WorldSnapshot.FishRecord`,
`WorldSave.FishRecord`) — the exact shape of change that produced Milestone 10's real bug
(`wanderAngle` missing from `WorldSave`, caught only by `WorldSaveTest`'s continuation-equivalence
check, not by any point-in-time inspection). Given that this simulation has no burrows, nests, or
other fixed structures to actually return to (SPEC.md §5.3's "ideas to consider" list treats
burrowing as its own separate future gene, implying territoriality isn't assumed to need one), "the
space this fish currently occupies" is a defensible reading of "home area" that sidesteps the whole
persistence surface — riding the existing per-tick separation query instead of adding a new
long-lived field and its associated save/load risk.

**The extra push rides the same spatial query as ordinary separation, rather than a second one.**
`FishSystem.stepOneFish` already runs one `spatialHash.queryRadius` per tick per fish for
separation (Milestone 2) — the cheapest way to add territoriality's same-species-specific
repulsion was inside that existing loop's neighbor iteration, checking `speciesId` equality and
scaling by the gene, rather than a second query at a different radius. This also means territorial
conflict and ordinary separation share the exact same distance-falloff shape (`weight / dist2`),
so a territorial fish's push against a same-species neighbor is a strict, consistent intensification
of the personal-space push every fish already exerts on everyone, not a differently-shaped force.

**The fight cost is charged once per tick, not once per same-species neighbor in range.** A
same-species-dense area (many neighbors within `separationRadius` simultaneously) would otherwise
make the cost scale with local crowding rather than with the actual behavioral commitment "this
fish is in conflict this tick" — the latter is what SPEC.md §5.3's "fights cost energy" describes,
a cost of *fighting*, not a cost proportional to how many potential opponents happen to be nearby.

## Milestone 20

**`huntingStyle` only adds pursuit movement — `attemptAttack`'s detection/catch mechanics are
completely untouched.** This was a deliberate scope boundary: the gene could have also modulated
`detectionChance` or `catchChance` (e.g., a pursuing fish being "louder"/more detectable, or an
ambush fish getting a stealth bonus), but that would have meant reasoning about interactions with
`preyColorPreference`/`preySizePreference`'s existing detection terms and `aggression`'s existing
attempt-gating simultaneously — three gene effects touching the same formula instead of one gene
touching a clearly separate concern (movement vs. the roll itself). Keeping `attemptAttack` as pure
"whatever's in range now, on this tick's roll" and letting `huntingStyle` only decide how a
predator gets into range in the first place is the same "narrower scope now" reasoning `visionRange`
used to justify not touching `mateSearchRadius`/`huntRadius` alongside its own food-sensing change.

**The cost is emergent from the *existing* movement-cost formula, not a new coefficient — the
first gene this session to lean on `movementCost` itself as its entire cost mechanism.** Every
other Stage-1 steering addition (`schoolingCohesion`/`Alignment`, `fleeDistance`, `preferredDepth`)
either paid no direct cost at all (purely opportunity-cost-shaped) or had its own dedicated tax.
`huntingStyle` doesn't need either: a fish that steers toward prey is, mechanically, just moving —
and this codebase already prices movement by speed² × mass every tick, for every fish, regardless
of why it's moving. Pursuing is expensive for exactly the reason ordinary swimming is expensive,
which is the most literal possible reading of SPEC.md §5.3's "pursuit needs speed": it needs
covering distance, and covering distance already costs energy here.

**`nearestPrey` mirrors `nearestThreat`'s structure almost line-for-line, rather than sharing code
with it.** Both scan the same kind of spatial-hash neighbor list for "the closest fish matching a
mass-based predicate," differing only in which side of the `mouthSize * mass` comparison they
check and what they return null for. A shared parameterized helper was considered; kept separate
because the two predicates read from different fish (attacker's own mass vs. every candidate's
mouth for `nearestThreat`; this fish's own `maxPreyMass` vs. every candidate's mass for
`nearestPrey`) and forcing them through one abstraction would have made both harder to read for a
marginal reduction in duplication — consistent with this project's general preference (see
CLAUDE.md's guidance and this file's own restraint elsewhere) for three similar lines over a
premature shared abstraction.

## Milestone 21

**A day/night cycle was built as real, working infrastructure (`EventScheduler`/`Environment`),
not stubbed just enough to give `activityCycle` something to react to.** SPEC.md §5.3 says activity
cycle explicitly "needs day/night cycle" — treating that as a real prerequisite rather than faking
a static light gradient meant extending `EventScheduler`'s existing seasonal-modulation pattern
(Milestone 10) with a third cyclic multiplier, and giving `Environment.lightAt` (which already
existed as a NEURAL brain input, Milestone 9, but had never varied over time) a `globalLightMultiplier`
field mirroring `globalTemperatureOffset`/`globalGrowthMultiplier` exactly. Disabled by default
(`dayNightEnabled = false`), matching `seasonsEnabled`'s own precedent — a config that never
mentions it behaves identically to before this feature existed, and the headless verification run
(which doesn't enable it) sees no light variation from it, the same way it's never exercised
seasons either.

**`activityCycle` defaults to `1.0`, deliberately mirroring `optimalTemperature`'s "default equals
the unmodified baseline exactly" property, not the more common zero-regression pattern this
session's other recent Behavior genes use.** `fleeDistance`/`huntingStyle`/`schoolingCohesion` all
default to a value that produces literally zero behavioral difference from before the gene existed,
for every fish everywhere. `activityCycle` can't fully replicate that: light varies by depth even
with no day/night cycle active (`lightAttenuationPerUnitDepth`), so *some* real mismatch is
unavoidable for any fish not exactly at the surface, regardless of default. `1.0` was chosen
specifically because it zeroes out the mismatch at `y=0` exactly — every population's spawn depth
in this simulation's convention — the same choice `optimalTemperature`'s default (`15`, matching
the default biome's own temperature at that same `y=0`) already made for an analogous depth-varying
quantity back in Milestone 4. Confirmed by the full test suite passing unmodified: apparently no
existing test's fish sits deep enough, or its assertions are loose enough, for the small residual
depth-driven mismatch tax to matter.

**The mismatch tax is a direct additive cost, not a rewire of `detectionChance`'s existing
sense-gene formulas, even though SPEC.md §5.3 phrases the tradeoff as "matches or mismatches sense
genes."** A literal reading would have meant `activityCycle` modulating `preyColorPreference`/
`preySizePreference`'s contribution to detection chance depending on light level — but that
would have meant three gene effects (`activityCycle`, plus the two existing preference genes)
interacting in one formula simultaneously, each shift compounding the others' already-established
behavior in ways nobody could verify in isolation. A direct tax scaled by mismatch achieves the
same qualitative story (being active at the wrong time is costly) without touching a formula this
session has already carefully tuned twice.

## Milestone 22

**`parentalCare` is modeled entirely inside one reproduction event, not as an ongoing per-fish
guarding state — the same persistence-avoidance reasoning `territoriality` (Milestone 19) already
established, applied again.** A literal "this fish is currently guarding its brood" state would
need a new field surviving `FishPopulation`'s swap-remove and capacity growth, *and* both save/load
DTOs (`WorldSnapshot.FishRecord`, `WorldSave.FishRecord`) — precisely the shape of change that
produced a real bug once this session already (`wanderAngle` missing from `WorldSave`, caught only
by `WorldSaveTest`'s continuation-equivalence check, Milestone 10). Two milestones in a row now
have deliberately traded a more literal reading of their SPEC.md §5.3 entry for a design that
avoids that specific, previously-realized risk — this project's memory of its own past bug is
starting to visibly shape how new genes get scoped, not just what they do.

**The offspring bonus and the parent's guarding cost are both computed once per reproduction
event and reused consistently, rather than each independently re-deriving `parentalCare` from the
parent's genome.** `parentalCareBonus`/`guardingCost` are local variables computed once at the top
of each `reproduce()` iteration and referenced by both the `totalCost` calculation (what the parent
pays) and the `fish.spawn(...)` call inside the clutch loop (what each offspring receives) — so a
parent's investment and its cost are guaranteed to reflect the exact same `parentalCare` reading,
never two different genome lookups that could in principle diverge if the method were restructured
later.

**No new RNG draws, no new spatial queries — the entire feature lives in arithmetic already
computed on data `reproduce()` already had in hand.** Unlike several of this session's other
additions (`aggression`'s attempt roll, `fleeDistance`/`huntingStyle`'s neighbor queries), this
gene needed neither: `eggEnergy`, `clutchSize`, and the parent's own energy were already being read
and spent in this exact function before `parentalCare` existed. This kept the change's blast radius
to a handful of lines inside one existing method, and is reflected in the result — zero pre-existing
tests needed fixing, the cleanest verification outcome of any gene added this session apart from
`preySizePreference`/`preferredDepth`/`territoriality`/`huntingStyle`.

## Milestone 23

**`colorDiscrimination` scales only `detectionChance`'s `contrast` term, not the formula's other
two additive terms (`preyColorPreference`'s `preferenceMatch`, `preySizePreference`'s `sizeMatch`)
or the formula as a whole.** This was flagged as a risk to actively avoid back in Milestone 21's
entry, before this gene was even designed: "three gene effects touching the same formula instead
of one gene touching a clearly separate concern." `colorDiscrimination` is exactly that separate
concern — "see through camouflage" is specifically about the contrast signal, not about which hue
or size a predator prefers — so multiplying only that one term in before the sum keeps the other
two exactly as tuned in Milestones 6 and 17, with nothing new to verify about how they interact.

**Verified with a many-trials win-rate measurement (40 seeds), not a single deterministic run —
the first gene this session to need that pattern for its own test, though `WorldSelectionTest`
already established it project-wide.** Every other detection-affecting gene this session
(`preyColorPreference`'s existing tests, `preySizePreference`) could be verified with `baseDetectionChance`/
`baseCatchChance` pushed to near-certain values, making the outcome deterministic enough for a
single-seed assertion. `colorDiscrimination`'s whole effect is on a *probability* that's neither
near 0 nor near 1 by design (a "sometimes notices, sometimes doesn't" camouflage scenario is the
only setting where the gene does anything interesting) — genuinely probabilistic, so the test
measures a catch rate across many seeds and asserts the higher-discrimination rate is greater,
the same statistical-measurement approach `WorldSelectionTest` uses for evolutionary outcomes,
applied here to a single formula instead of a multi-generation run.

## Milestone 24

**`lateralLineSensitivity` extends `fleeDistance`'s existing detection radius rather than opening
a second, independent "notice a threat" pathway.** SPEC.md §5.3 describes it generically ("detect
nearby movement"), which could have meant its own trigger for fleeing, decoupled from `fleeDistance`
entirely. That would have doubled the surface needing verification — two independent conditions
under which a fish starts fleeing, instead of one condition with two contributing genes — for a
sense whose biological role (a lateral line organ) is naturally an *enhancement* to an existing
danger-sensing behavior, not a wholly separate one. Extending the radius keeps `nearestThreat`'s
own gating (`fleeDistance > 0`) as the single trigger, with `lateralLineSensitivity` only ever
mattering once that trigger is already live.

**Cost uses the `jawStrength`/`spines`/`toxicity` upkeep pattern, not the `visionRange`/
`colorDiscrimination`/`fatStorageCapacity` one-sided-tax pattern — the two established cost shapes
this session has settled into for Senses/Physiology genes, applied to whichever one actually fits.**
The one-sided-tax shape exists specifically for genes whose neutral "hasn't evolved this" value is
`1.0` (a multiplier), so only exceeding baseline costs anything. `lateralLineSensitivity`'s neutral
value is `0` (no organ at all), the same shape `jawStrength`/`spines`/`toxicity` already have — a
physical structure that costs upkeep in proportion to how much of it exists, checked at design time
against the *existing* precedent rather than defaulting to whichever pattern was used most recently.

**A test-writing bug, not a production one, was the actual failure caught this milestone.** The
first version of `lateralLineSensitivityExtendsTheFleeDistanceRadius` copied the
`minCarnivoryToHunt = 2.0` override several other tests use specifically to *suppress* predation —
but this test's whole point was to have `nearestThreat` recognize the predator as a threat, and
that same predicate checks `candidateDiet >= minCarnivoryToHunt`. Setting it to `2.0` (above the
gene's own max of `1.0`) made the predator un-recognizable as a threat regardless of radius,
so neither the baseline nor the extended-radius case ever fled — both gaps came back identically at
the 70-unit starting distance. Caught by the test's own assertion failing exactly as designed, not
by a subtler numeric mismatch; fixed by leaving `minCarnivoryToHunt` at its default, relying on
`huntRadius`'s own much shorter range (40, well under the 70-unit starting gap) to keep the
predator from actually landing a catch during the test instead.

## Milestone 25

**`fieldOfView`'s cost is a foregone detection-range bonus, not an energy tax — a third cost shape
alongside this session's two established ones, chosen because the other two structurally don't
fit here.** The one-sided-tax pattern (`visionRange`/`colorDiscrimination`/`fatStorageCapacity`)
needs a neutral value that's cheap to sit at while a *different* value is expensive; the constant-
upkeep pattern (`jawStrength`/`lateralLineSensitivity`) needs a `0` "doesn't exist yet" state. Field
of view has neither: SPEC.md §5.3's described benefit ("wider awareness") and the gene's own most
defensible default (a fish that hasn't specialized plausibly sees all around, `1.0`) are the *same*
value, so there's no direction to tax that doesn't either charge the default something (the
`aggression`/`activityCycle` path) or tax nothing at all (silently defeating the gene's own SPEC-
described tradeoff). Making the cost a *foregone* range bonus instead — something only a narrower
cone receives — sidesteps the dilemma: nothing is ever charged to anyone, but wide awareness and
long acuity are still a genuine two-sided choice, verified by the full test suite passing with
zero regressions (the geometry guarantees `1.0` is a structural no-op, not just an empirically
lucky one).

**Two bugs surfaced during testing, both in the test file, both from forgetting an
already-implemented mechanic was still live — worth recording as a pattern, not just fixing.** The
first test placed its fish exactly at `worldHeight / 2`, which happens to be `preferredDepth`'s own
default target (Milestone 18); the moment the fish drifted even slightly, that always-on pull
reasserted itself and produced motion that looked like (but wasn't) a field-of-view effect —
diagnosed by adding temporary debug prints of `ax`/`ay` directly in `FishSystem.stepOneFish` and
recognizing the magnitude (`15.0`) as `preferredDepthWeight`'s exact value, not `fleeWeight`'s
(`70.0`). The second was a plain logic error: with the prey deliberately set up already drifting
toward the threat (so there'd be something for the range bonus to detect), a correctly-fleeing
fish ends up *farther* from an undetected baseline that keeps closing in on its own — the initial
assertion had this backwards. Thirteen genes into this session, the genes already built are dense
enough that a new test's "obviously fine" setup (a round starting coordinate, an undisturbed
initial velocity) can silently collide with one of them; the fix in both cases was recognizing the
collision, not doubting the new gene's own logic.

## Milestone 26

**`growthRate` deliberately does not implement growth.** SPEC.md §5.3's "reach adult size faster"
describes a fish's body actually changing size over time — this codebase caches `bodyLength`/mass
once at spawn (`FishPopulation`) and never touches it again, read by movement cost, basal
metabolism, eating rate, `maxPreyMass`, and predation eligibility throughout `FishSystem`. Making
size genuinely time-varying would mean either recomputing effective mass from age+genome at every
one of those call sites, or updating the cached field once per tick and trusting every downstream
reader to tolerate a moving target — either way, a change touching most of this simulation's core
mechanics, for a single line in SPEC.md §5.3's Physiology table. That's a fundamentally different
scope of work than a gene addition, and out of proportion to what this milestone could respons-
ibly verify. The gene instead speeds up or slows down a fading tax derived from the fish's own
already-tracked `age`, representing the *cost* half of growth ("higher energy demand while young")
honestly while leaving the *benefit* half (actual size) as an explicit known simplification.

**Chose the `EventsConfig.seasonsEnabled`/`dayNightEnabled` "off by default" pattern over a
zero-regression gene default, for the same underlying reason `activityCycle` couldn't use a pure
zero-regression default either.** A fresh-spawned fish is always at `age = 0` — the exact point
where the youth tax is at its *maximum*, not its minimum — so no `growthRate` default value could
make the tax a no-op for a newly-spawned population the way `visionRange=1.0` or `fleeDistance=0`
do for their own mechanics. Rather than accept a real default cost (the `aggression`/
`activityCycle` path, which needs re-verifying whatever it touches) for a mechanic whose other half
isn't even built, gating the entire feature behind a config flag that defaults to disabled sidesteps
the question: existing tests and the default headless run see zero behavioral change, and the
mechanic is verified directly by tests that explicitly turn it on, the same way `EventSchedulerTest`
verifies seasons/day-night by explicitly enabling them rather than relying on the ambient default
config to exercise them.

**Reused `age`, not a new persisted field — continuing this session's now-established caution around
adding per-fish state.** `fish.age(i)` already exists, is already read elsewhere (`maturityAge`'s
gate), and is already correctly threaded through both save/load paths from long before this
milestone. Deriving `growthProgress` from it fresh each tick means `growthRate` carries zero new
persistence risk, unlike a hypothetical "current size" field would have — the third gene in a row
(after `territoriality` and `parentalCare`) to actively route around the `wanderAngle`/`WorldSave`
bug class from Milestone 10 rather than risk repeating it.
