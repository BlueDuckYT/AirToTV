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
