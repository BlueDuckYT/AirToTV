# Architecture

See `SPEC.md` for the full design. This document tracks how the codebase is actually organized
as it grows, milestone by milestone.

## Modules

```
sim/       Pure Java. World, fish, genome, ecology, speciation, stats. No LibGDX imports, ever.
core/      LibGDX rendering, camera, input, UI. Reads sim state; never mutates it except by
           calling World.step() at tick boundaries.
lwjgl3/    Desktop launcher (LWJGL3 backend).
headless/  Plain-Java CLI runner for fast, graphics-free experiments. Does not depend on
           LibGDX at all, only on sim.
configs/   JSON world/config presets, e.g. configs/default.json.
docs/      This directory.
```

`sim` is a `java-library` Gradle module with no LibGDX dependency of any kind — that's the hard
rule from SPEC.md §3.1. `core` depends on `sim` plus LibGDX. `lwjgl3` and `headless` are thin
launchers; `lwjgl3` depends on `core`, `headless` depends only on `sim`.

## Simulation loop (SPEC.md §3.2)

`com.fishsim.sim.world.World` is the simulation root: pure state plus a `step()` method that
advances exactly one fixed tick. It has no notion of wall-clock time — something else decides
*when* to call `step()`:

- **core** (`FishSimApp`) uses `com.fishsim.sim.time.FixedTimestepAccumulator` to convert each
  LibGDX frame's real delta time into a whole number of ticks, respecting the user's chosen
  speed (pause / 1x / 2x / 5x / 10x) via `TimeControl`. A `MAX` mode instead runs `step()` in a
  tight loop for a fixed real-time budget per frame ("run as many ticks as possible, render
  occasionally").
- **headless** (`HeadlessRunner`) just calls `step()` in a tight loop for the requested tick
  count — no accumulator needed since there's no frame to synchronize with.

`FixedTimestepAccumulator` lives in `sim`, not `core`, even though only `core` uses it today:
it's pure math with no rendering dependency, so it's cheap to unit test in isolation, and
`headless` could reuse it later (e.g. to simulate at a bounded real-time rate for a livestream).

## Determinism (SPEC.md §3.3)

`com.fishsim.sim.rng.Rng` wraps `SplittableRandom` and is the *only* permitted source of
randomness in `sim`. `World` owns one `Rng`; subsystems that need their own independent stream
(a fish, a region) should call `Rng.split()` rather than sharing the parent stream, so that
adding/removing draws in one subsystem doesn't perturb another's sequence.

`World.stateHash()` folds the tick count, an RNG draw, fish count/energy, and algae energy
together every tick (SplitMix64 mixer). Its job is to give the determinism test
(`WorldDeterminismTest`) something concrete to compare; as more per-tick systems exist, they
should fold their own state into it too.

## Config (SPEC.md §3.4)

`com.fishsim.sim.config.SimConfig` is a plain field-only POJO loaded from JSON via Gson
(`ConfigLoader`). See `docs/CONFIG.md` for the field list. Missing fields fall back to the
Java field initializers, so a config file only needs to specify what it overrides.

`core` locates `configs/default.json` by searching upward from the working directory
(`ConfigLocator`), since the working directory at dev-time varies by how the app is launched.
`headless` takes an explicit `--config` path instead (SPEC.md §8), matching the CLI examples.
`ConfigLocator.findProjectRoot()` also resolves other repo-root-relative paths a loaded config
references (currently just `environment.mapImage`, Milestone 5) — `sim` opens whatever path it's
given with no cwd-search of its own, so translating a relative path into one that actually opens
is each launcher's job; `core`'s is non-trivial since its working directory is `assets/` (for
LibGDX's own internal-asset loading), not the repo root.

## Ecology and fish (SPEC.md §4.1–§4.4, §4.6 stage 1)

- `com.fishsim.sim.ecology.AlgaeGrid`: a uniform grid storing energy directly per cell (not a
  separate "density" converted at eating time). Grows logistically toward a per-cell cap each
  tick, then optionally diffuses to neighbors via an exact energy-conserving edge-flux exchange
  (visits every grid edge once; see the class doc for why a naive neighbor-average blur doesn't
  conserve exactly on an irregular boundary). `World.step()` calls `AlgaeGrid.step()` before the
  fish system runs, so fish eat from already-grown cells.
- `com.fishsim.sim.fish.FishPopulation`: struct-of-arrays fish storage (SPEC.md §2's preferred
  data-oriented/pooled-entity style). Fish are identified purely by array index; `remove()` is
  swap-remove, so an index is only stable within one tick.
- `com.fishsim.sim.fish.FishSystem`: per-tick behavior — gene-weighted steering will arrive with
  Milestone 3's genome; for now every fish uses the same `FishConfig` weights. Combines three
  steering forces (wander via a persistent random-walked heading, seek the richest nearby algae
  cell, soft fish-fish separation via the spatial hash), integrates drag-based physics, clamps to
  world bounds, then handles eating, basal metabolism (`mass^0.75`, Kleiber's law), movement cost
  (`speed² * mass`), aging, and death. Iterates fish **backward** so a mid-loop swap-remove is
  safe (the fish swapped into the current slot is always one already visited this tick).
- `com.fishsim.sim.spatial.SpatialHash` + `IntList`: a uniform-grid neighbor index (SPEC.md
  §4.4), rebuilt from scratch every tick but allocation-free to rebuild (bucket arrays are
  cleared and reused, not reallocated). Used today for fish-fish separation queries; food lookups
  don't need it since `AlgaeGrid` is already a grid. `queryRadius` filters to exact circular
  distance using caller-supplied position arrays, so results match a brute-force check exactly
  (`SpatialHashTest`).

Death currently destroys the dying fish's stored energy rather than returning it to the
environment — there's no corpse/detritus system yet (SPEC.md §4.2, arriving with predation in
Milestone 6). This is why `World.totalSystemEnergy()` can drop sharply when fish die off; it
never *increases* without algae growth, which is the invariant `WorldEnergyConservationTest`
actually checks (SPEC.md §11).

## Genetics (SPEC.md §5, §4.7)

- `com.fishsim.sim.genetics.GeneRegistry`: an ordered list of `GeneDef`s; a gene's registration
  order is its index into every `Genome`'s `float[]`. `GeneRegistry.STANDARD` is the sim's one
  registry, with `*_INDEX` constants for genes that specific systems (fish physics, rendering)
  need to read directly; generic code (future inspector/stats) should iterate `genes()` instead.
- `Genome`: one float per registered gene. `mutate()` implements SPEC.md §4.7 exactly — each gene
  independently has `mutationRate` chance to mutate, by Gaussian noise scaled by that gene's
  `mutationScale` (rarely, `rareMutationScaleMultiplier` times larger), clamped to range.
- `GeneticDistance`: weighted, range-normalized Euclidean distance (SPEC.md §5.2). Built ahead of
  its main use case (mate compatibility/speciation, Milestone 7) per the SPEC.md §11 test list,
  but got an earlier one: Milestone 6's cannibalism penalty uses it as a "same species?" proxy
  (see below) since there's no formal species concept yet.
- Body mass and metabolism rate are read from the genome once at birth and cached in
  `FishPopulation`'s plain arrays (see the class doc) — the per-tick hot loop never touches a
  `Genome` object. `FishSystem.reproduce()` runs as a second pass after the main physics/death
  loop each tick: eligible fish (energy above their own `reproductionEnergyThreshold` gene) spawn
  `clutchSize` mutated-clone offspring, scattered near the parent, paying `clutchSize × eggEnergy`
  from their own energy.

## Tradeoffs (SPEC.md §12 Milestone 4)

`bodyLength` and `metabolismRate` each carry both a cost and a benefit, so selection has an actual
tradeoff to weigh rather than a one-directional pressure toward a gene's minimum:

- `bodyLength` doubles as mass, which costs more in basal metabolism and movement (Milestones
  2-3) but also raises the per-tick eating-rate ceiling (`eatRate × mass^0.75`, same exponent as
  basal metabolism, deliberately — see `docs/DECISIONS.md`).
- `metabolismRate` costs energy every tick but also scales `maxSpeed`/`maxAcceleration` via a
  cached `speedMultiplier = metabolismRate / GeneRegistry.METABOLISM_RATE_DEFAULT` in
  `FishPopulation` (same caching pattern as mass, for the same hot-loop reason).

`sim.world.WorldSelectionTest` verifies selection actually acts on this (SPEC.md's explicit
Milestone 4 requirement) by seeding a 50/50 mix of two genotypes and measuring which one a real
reproduction/death run under scarcity ends up dominated by, rather than asserting an assumed
direction. The measured result was not the first guess — see `docs/GENES.md`'s "What Milestone 4
changed" section and `docs/DECISIONS.md` for the full story.

## Environment (SPEC.md §4.9, Milestone 5)

- `com.fishsim.sim.environment.Biome`: resolved runtime form of a `BiomeSpec` (temperature,
  light, `foodGrowthMultiplier`, current vector, background hue).
- `BiomeMap`: a grid of `Biome`s loaded from a PNG (`javax.imageio` — part of the JDK's
  `java.desktop` module, not LibGDX, so still legal in `sim`) whose pixel colors are matched
  (nearest, for anti-aliased edges) against each biome's `mapColor`. The image's own pixel
  dimensions become the biome grid's resolution, independent of the algae grid's cell size.
  `BiomeMap.uniform()` skips image I/O entirely for tests and for a config with no `mapImage` set
  (see `EnvironmentConfig`'s doc — this is what keeps `new SimConfig()` filesystem-free, so every
  pre-Milestone-5 unit test still works unmodified).
- `Barrier`/`BarrierSet`: rectangular no-entry zones, toggleable at runtime (`setActive`) to
  script a vicariance event. A wall "with a gap" is just two barriers with space between them.
- `Environment`: the facade `FishSystem`/`AlgaeGrid`/rendering actually query — combines the
  biome map, barriers, and a depth gradient (`y=0` shallow/surface, increasing `y` is deeper):
  temperature drops linearly with depth, light attenuates exponentially (Beer-Lambert-like).

How this reaches fish: `FishSystem` adds the biome's current vector as a steering force, reverts
a move entirely if it would enter an active barrier (simple and correct as long as a barrier is
at least as thick as one tick's worth of max movement), and charges an energy penalty scaled by
how far the local temperature is from the fish's own `optimalTemperature` gene beyond its
`temperatureTolerance` gene (plus a small constant tax on tolerance width itself — otherwise wide
tolerance would be a free upgrade). `AlgaeGrid.step(config, environment)` scales each cell's
growth by its biome's `foodGrowthMultiplier`. See `docs/GENES.md` for the two new genes and
`docs/DECISIONS.md` for why `EnvironmentConfig` defaults to a single uniform biome with no image.

## Predation (SPEC.md §4.8, Milestone 6)

"Predators are not a separate class" — `FishSystem.predate()` is a third per-tick pass (after the
main movement/death pass and `reproduce()`), over every fish, not a separate population. Split
into three parts:

1. **Targeting** (`attemptAttack`): for each fish with `dietPosition` above
   `fish.minCarnivoryToHunt`, query the spatial hash (rebuilt again here — positions moved and
   newborns appeared since the top-of-tick rebuild) within `fish.huntRadius`, filter to candidates
   small enough for `mouthSize`, and pick the most *detectable* one.
2. **Detection** (`detectionChance`): camouflage contrast (circular hue distance between prey
   `bodyHue` and the local biome's `backgroundHue`) plus the predator's own `preyColorPreference`
   match, falling off with distance. One roll decides whether the predator notices its best
   candidate at all this tick.
3. **Catch** (`catchChance`): jaw strength vs. armor and spines, plus relative speed. A second
   roll decides whether a noticed attack actually lands. `resolveKill` then transfers energy
   (prey's stored energy + `meatEnergyPerMass * mass`, split by `dietPosition` the same way
   plant-eating splits by `1 - dietPosition`), applies the cannibalism penalty and toxicity
   damage, and routes the digestion-inefficiency leftover to `AlgaeGrid.add()` as detritus.

**Why predation is its own pass instead of folded into the main per-fish loop**: the main loop's
backward iteration is only safe for *self*-removal (a fish that dies, swaps with the current last
alive slot). A kill removes a *different* fish, whose index has no fixed relationship to the
attacker's — making that safe inline would need the same delicate reasoning the death-swap-remove
trick relies on, but for two independent indices instead of one. Instead, `predate()` never
removes anyone: a kill just sets the prey's energy to a negative sentinel, and a dedicated cleanup
pass afterward (identical in shape to the main loop's own death handling) removes every
negative-energy fish. That cleanup pass is safe by the same self-removal reasoning as everywhere
else, because by the time it runs, "who died" is already fully decided and fixed.

No active hunting/chase steering exists yet — see `docs/DECISIONS.md` for why predation is
opportunistic (proximity + a roll) rather than pursuit in v1.

The default world starts herbivore-leaning (`dietPosition` default `0.15`) so predation has to
be discovered by mutation on its own, per SPEC.md §4.8. `World.founderGenome()` reads
`fish.founderGeneOverrides` (gene id -> value, applied to founders only) to support SPEC.md
§4.8's "seed predators" preset instead — `configs/seed-predators.json` sets `dietPosition`,
`mouthSize`, and `jawStrength` there to start with carnivore-leaning founders.

## Sexual reproduction, mate choice, and speciation (SPEC.md §4.7, §6, Milestone 7)

`FishSystem.reproduce()` is unchanged in shape (a second per-tick pass, over the post-death
population) but now branches per reproduction event: each eligible fish rolls its own
`sexualReproductionTendency` gene to pick asexual (clone + mutate) or sexual (crossover + mutate).
Sexual reproduction calls a new private `findMate()`, which queries the (already-rebuilt-this-pass)
spatial hash within `fish.mateSearchRadius` for the closest-preference candidate that is willing,
genetically compatible, and within this fish's own hue-preference window (all three gated — see
`docs/GENES.md`'s "What Milestone 7 added" for the exact rules). A clutch's members are each an
independent crossover (`Genome.crossoverWith`, blended per-gene with an independent random weight),
not clones of one crossover result — real siblings from one mating are genetically distinct from
each other too.

`com.fishsim.sim.fish.FishPopulation` gained lineage-tracking arrays parallel to its existing
struct-of-arrays fields: a unique `fishId` (monotonic counter, never reused, so a fish keeps a
stable identity across a lifetime that `remove()`'s swap-remove would otherwise obscure),
`parentAId`/`parentBId` (`NO_PARENT` for the asexual case's missing second parent, or for founder
fish), `generation`, and `speciesId`/`birthSpeciesId` (the latter fixed at spawn, the former
updated live by reclustering — see below for why they're different fields).

`com.fishsim.sim.species.SpeciesTracker` (new package) does NEAT-style threshold clustering: every
`species.reclusterIntervalTicks`, every living fish is matched against existing species'
representative genomes (a running centroid recomputed each pass, not a frozen founder snapshot) via
`GeneticDistance`; a fish matching none founds a new species. The critical implementation subtlety:
a fish must be able to match against species founded *earlier in the same pass*, not only
pre-existing ones — the very first-ever reclustering pass starts with zero species, so without this
every fish in a uniform population would found its own singleton species instead of the whole
population correctly clustering into one. `SpeciesTracker` accumulates newly-founded species into
growable `List<double[]>`/`List<Integer>` centroid/count buffers (rather than a fixed-size array
sized from a pre-pass snapshot) specifically so this works.

A new species' `parentSpeciesId` comes from its founding fish's own `birthSpeciesId` — the species
its parent(s) actually belonged to at the fish's birth, recorded once at spawn time — not a
distance-based guess made at clustering time. This makes phylogeny a fact derived from lineage,
consistent with SPEC.md §4.7's "every fish records ... species ID at birth," rather than an
approximation that could disagree with itself between reclustering passes.

Species get deterministic, RNG-free identity: `com.fishsim.sim.species.SpeciesNamer` generates a
two-word pseudo-Latin name as a pure function of a species' integer id, and `colorHue` steps by the
golden-ratio conjugate (`(id * 0.6180339887...) % 1.0`) for well-distributed, visually distinct
hues in sequence — both deliberately *not* drawn from `Rng`, since species creation happening at an
arbitrary recluster tick shouldn't perturb the simulation's one deterministic random stream (see
"Determinism" above). Notable events (new species, extinction) are recorded as `SpeciesEvent`s
(`world.getSpeciesTracker().events()`) and written to `events.log` by the headless runner (see
"CLI / headless output" below); extinction is detected the pass a species' `currentPopulation`
drops to (and stays at) zero.

`World.stateHash()` folds in `speciesTracker.livingSpeciesCount()` and `allSpecies().size()` so the
determinism test also covers speciation, not just population/energy.

## CLI / headless output (SPEC.md §8)

`HeadlessRunner` writes four files per run into `--out`: `summary.txt` (timing, determinism-check
state hash, final population/energy/species-count snapshot), `stats.csv` (population/food/energy
and per-gene means sampled over time, via `StatsWriter`), `species.json` (the full phylogenetic
tree — every species ever recorded, alive or extinct, as a flat `SpeciesSummary` list in id order,
via `SpeciesJsonWriter`/Gson), and `events.log` (one line per `SpeciesEvent`, `toString()`-formatted
as `[tick N] message`). `SpeciesSummary` is a small dedicated DTO rather than serializing `Species`
directly, so the JSON shape (id, name, parent species id, birth/extinction tick, peak/current
population, color hue, representative genome as gene-id → value pairs) is an intentional public
contract instead of accidentally exposing `Species`'s internal mutable fields.

## Population history and lifetime fish stats (SPEC.md §7.3, Milestone 8)

- `com.fishsim.sim.stats.PopulationHistory`: a bounded in-memory ring buffer of `HistorySample`s
  (tick, total fish/algae/system energy, per-living-species population, per-gene population
  means), sampled every `historySampleIntervalTicks` and capped at `historyMaxSamples` — distinct
  from `headless`'s `stats.csv`, which writes every sample to disk for one long run; this exists
  for a live UI to redraw every frame without growing memory for the life of the app. `World.step()`
  calls `history.maybeSample(...)` after reclustering, every tick (a no-op most ticks); `World.
  getHistory()` exposes it read-only.
- `FishPopulation` gained two more parallel arrays, `killCount`/`childrenCount` — cumulative
  lifetime counters for the inspector panel (SPEC.md §7.3: "children count, kills"), incremented
  by `FishSystem.resolveKill()` (the attacker) and `FishSystem.reproduce()` (both parents, for a
  sexual clutch). They reset to 0 for a newly spawned fish and are lost when that fish dies, same
  as every other per-fish field — the point is a living fish's own history, not a permanent record.
- `World.snapshot()`/`World.restoreSnapshot(WorldSnapshot)` (SPEC.md §7.4): captures/replaces the
  fish population and algae grid (plus the tick counter). Deliberately not a full deterministic
  checkpoint — `Rng`'s underlying `SplittableRandom` exposes no way to read or restore internal
  state, and restored fish get fresh `fishId`s from `FishPopulation`'s own counter — so ticks after
  a restore will not replay identically to the ones that followed the first time. See
  `WorldSnapshot`'s class doc and `docs/DECISIONS.md`.
- `World.spawnFish(...)`/`World.killFish(fishId)`/`World.setBarrierActive(id, active)`: a small,
  explicit exception to "the renderer never mutates world state" (SPEC.md §3.1) for SPEC.md §7.3's
  "World controls" panel (spawn fish, toggle barriers) — deliberate, narrow, user-triggered
  commands applied immediately, not incidental per-frame mutation from rendering code. `core` has
  no other way to reach into `World`'s mutable state.

## Rendering and UI (SPEC.md §7, Milestone 8)

Everything below lives in `core`, which is the only module allowed to depend on LibGDX (SPEC.md
§3.1); `sim` stays exactly as unaware of rendering as before.

### Procedural fish sprites and LOD (SPEC.md §7.1)

`FishSpriteCache` builds a small multi-frame animated sprite (a body silhouette drawn with
`Pixmap` primitives, baked to a `Texture`) for each distinct combination of *shape*-relevant genes
— mouth notch size (`mouthSize`), dorsal spine count (`spines`), armor scale-lines (`armor`), a
toxicity warning-band pattern (`toxicity` above a threshold), and tail fin size (`metabolismRate`,
a creative stand-in for SPEC.md §5.3's undefined "tail and fin sizes" gene). Each gene is quantized
into a handful of buckets, so the cache stays bounded (at most a few hundred textures) rather than
growing with population size or genetic diversity. `bodyLength` and `bodyHue` are deliberately
*not* cache keys: body size is a uniform draw-time scale and hue a draw-time tint (`FishRenderer`),
so one cached grayscale shape works at any size and under any of the three color overlay modes
without multiplying the cache by them.

`FishRenderer` switches between two paths per frame (SPEC.md §7.1's explicit LOD requirement):
**detailed** (camera zoomed in and population below a threshold) draws the cached animated sprite,
tinted by the current color mode and scaled by `bodyLength`, with tail-sway animation whose
frequency scales with the fish's own speed; **simple** (zoomed out or a high fish count) falls back
to the original flat-colored triangle via `ShapeRenderer` — one shape draw instead of a batched
sprite per fish.

### Overlays, camera, and selection (SPEC.md §7.2)

- `ViewState`: one shared, mutable holder (selected fish/species id, color mode, which overlays
  are on, hide-UI/cinematic/recording flags) — read and written directly by input handling,
  renderers, and UI panels alike; simpler than threading a dozen callbacks between them, and
  there's exactly one instance, owned by `FishSimApp`.
- `FishRenderer`'s color mode (natural/species/diet, SPEC.md §7.2) reads `ViewState.colorMode`;
  species color looks up the fish's `speciesId` in `SpeciesTracker`, diet interpolates hue from
  green (herbivore) to red (carnivore) by `dietPosition`.
- `OverlayRenderer`: temperature heat map (samples `Environment.temperatureAt` on a fixed-resolution
  grid, independent of the biome map's own resolution) and the fish-fish spatial hash's cell grid
  (drawn from `fish.spatialCellSize` directly — `SpatialHash` itself stays internal to
  `FishSystem`, no new accessor needed). "Vision cones" are drawn only for the *selected* fish
  (hunt radius, mate-search radius) rather than the whole population, which would be unreadable
  clutter at real population sizes.
- `CameraController` gained smooth follow (exponential lerp toward a selected fish's position,
  cancelled for that frame by manual panning) and a slow idle drift for "cinematic" mode (SPEC.md
  §7.4).
- Click-to-select (`AppInputProcessor.touchDown` -> `FishSimApp.selectFishAtScreen`): unprojects
  the click through the world camera and picks the nearest fish within a zoom-scaled radius, by
  `fishId` (not array index — indices churn every tick via swap-remove).

### UI panels (SPEC.md §7.3) — VisUI

`core/build.gradle` already depended on `com.kotcrab.vis:vis-ui` (from the original gdx-liftoff
scaffold) though nothing used it before this milestone — it ships a ready-made scene2d skin, so no
hand-built widget skin was needed. `MainUi` assembles one `Stage`: `InspectorPanel` docked
permanently on the left (genome bars via the reusable `GenomeBarsTable`, energy/age/generation/
species/parents/children/kills, a heuristic "current behavior state" label, and follow/view-lineage/
clone/kill buttons), and the rest as tabs on the right (`PopulationGraphChart`, `TraitsPanel`,
`PhylogeneticTreePanel`, `EventLogPanel`, `WorldControlsPanel`) since showing everything at once
would leave no room for the world view.

`ChartWidget` is the shared base for the four custom-drawn charts (scene2d has no charting
widget): it flushes the scene2d `Batch`, draws with a `ShapeRenderer` against the stage's own
camera, then resumes the batch — the standard pattern for mixing immediate-mode shapes into an
otherwise-Batch-only UI. `PopulationGraphChart` stacks living-species populations per historical
sample (colored by each species' fixed `colorHue`, stacked in ascending id order for a
frame-to-frame-consistent look) plus independently-normalized fish/food/system-energy trend lines.
`TraitsPanel` groups `TraitGraphChart` (population mean of the selected gene over time, or a
live per-species snapshot) and `HistogramChart` (current-population distribution) under one shared
gene dropdown. `PhylogeneticTreeChart` lays out species rows via a pre-order depth-first walk of
the parent/child tree (every species has exactly one parent, so this is a real tree, not a general
graph) — click a branch to inspect that species' representative genome.

The root `VisTable` is explicitly `Touchable.childrenOnly`: it spans the whole screen for layout,
but a click on the empty middle area (the world view) must fall through to
`AppInputProcessor.touchDown`'s click-to-select instead of being swallowed by the root table
itself, which would otherwise report a hit anywhere within its full-screen bounds regardless of
whether a child actor is actually there.

### Video-friendly features (SPEC.md §7.4)

`ScreenshotUtil` writes PNGs to `screenshots/`/`recordings/<session>/` (both gitignored) via
`ScreenUtils.getFrameBufferPixmap` + `PixmapIO.writePNG` — frame export hands a content creator a
numbered PNG sequence for an external encoder rather than assembling a video itself (no ffmpeg
dependency). Hide-UI (`ViewState.hideUi`) just skips `stage.draw()` and the HUD text for a frame,
leaving only the world render. Snapshot/restore is `World.snapshot()`/`restoreSnapshot()` (see
above) triggered by F5/F9.

### Draw order and camera setup

`FishSimApp` owns an `OrthographicCamera` for world-space rendering (panned/zoomed by
`CameraController`) and a separate screen-space `hudCamera` for the tick/mode/fps/population
readout, so the HUD doesn't pan or zoom with the world. Draw order: `EnvironmentRenderer` (biome
background tint + active barriers as solid rock) underneath, `AlgaeRenderer` (food density, cells
tinted by energy, alpha-blended so the biome shows through barren cells, toggleable as of
Milestone 8), the temperature overlay (if on), `WorldRenderer` (bounds outline), the spatial-grid
overlay (if on), `FishRenderer`, the vision-cones overlay (if on), then the HUD text and VisUI
stage on top of everything (skipped entirely in hide-UI mode). `HsvColor` is a small shared
HSV→RGB helper (LibGDX's `Color` has no built-in HSV) used throughout `core`.

## Neural brains (SPEC.md §4.6 Stage 2, Milestone 9)

`com.fishsim.sim.brain.NeuralBrain`: a small fixed-topology feedforward network (16 inputs, a
configurable hidden layer, 5 outputs, tanh throughout) whose weights are a flat `float[]`, *not*
registry `GeneDef`s — SPEC.md §5.1 explicitly separates the two ("genes controlling neural weights
... live in a separate variable-length section of the genome"). `FishPopulation` carries one
nullable `NeuralBrain` per fish, parallel to `genome`; it's `null` for every fish unless
`brain.mode` is `NEURAL` or `HYBRID`, so a steering-only run allocates nothing extra and behaves
exactly as it did before this field existed — the whole feature is opt-in and additive.

`BrainConfig.mode` (`STEERING`/`NEURAL`/`HYBRID`, SPEC.md §4.6: "the config should allow choosing
steering, neural, or hybrid") is read at three points in `FishSystem`:

- **`stepOneFish`**: `STEERING` (default) is completely unchanged from pre-Milestone-9 code — the
  same wander/seek-food/separation forces, same RNG draw sequence, same every existing test still
  passing unmodified. `NEURAL` skips wander/seek-food entirely and drives movement purely from the
  brain's `turn`/`thrust` outputs (a heading offset from the current velocity heading, or the
  wander-angle fallback if not yet moving). `HYBRID` keeps the full steering vector — including
  Milestone 11's gene-driven schooling, below — and lets the brain modulate it further: an
  *additional* schooling-cohesion pull scaled by the "schooling urge" output (the brain has one
  schooling output, not separate cohesion/alignment ones like the genes, so this stays
  cohesion-only), then a rotation nudge and a magnitude scale from `turn`/`thrust`. Fish-fish
  separation runs in *every* mode — a physical personal-space constraint (SPEC.md §4.3), not an
  optional steering choice.
- **`predate`**: in `NEURAL`/`HYBRID`, a hunting-capable fish's "attack/eat" output must clear
  `brain.attackGateThreshold` before it even attempts a hunt this tick — an additional behavioral
  gate on top of the existing `dietPosition >= minCarnivoryToHunt` morphological gate, not a
  replacement for it.
- **`reproduce`**: in `NEURAL`/`HYBRID`, a fish that rolled a sexual-reproduction attempt (its own
  `sexualReproductionTendency` gene) also needs its "mate readiness" output to clear
  `brain.mateGateThreshold` before `findMate()` is even called.

Every one of those checks short-circuits on `mode == STEERING` before touching the brain at all
(`brainReady = mode == STEERING || evaluateBrain(...)[k] > threshold`, Java's `||` short-circuit),
so the default config's RNG draw sequence, and every existing test built against it, is provably
unaffected — this is the same "gate behind an opt-in mode" pattern used to keep `WorldSelectionTest`
etc. stable across Milestones 6-7's RNG-sequence-sensitivity lessons (`docs/DECISIONS.md`).

**Inputs** (`FishSystem.evaluateBrain`): direction/distance (normalized by `brain.senseRadius`) to
the nearest food cell, threat (a fish that could eat this one), prey (a fish this one could eat),
potential mate (willing + compatible, reusing `findMate()`'s own criteria via two extracted helper
methods), and same-species neighbor — all gathered from a single `brain.senseRadius` spatial-hash
query, classified in one pass; plus own energy (relative to `reproductionEnergyThreshold`), local
temperature (relative to `optimalTemperature`/`temperatureTolerance`), light, depth, age, and an
internal oscillator (`sin(2π·tick / brain.oscillatorPeriodTicks)`). Evaluated independently (with
fresh, current-position inputs) from each of the three call sites above rather than cached across
passes — simpler than reasoning about index churn (swap-remove) and newborns that didn't exist yet
when an earlier pass ran, at the cost of some redundant computation in `HYBRID` mode.

**Reproduction**: a brain-enabled fish's offspring get a brain the same way they get a genome —
asexual clone+mutate, or (for a sexual clutch) independent crossover per child +
mutate — via `NeuralBrain.crossoverWith`/`mutate`, mirroring `Genome`'s own methods exactly.
`FishSystem.ensureBrain` lazily creates a random brain for any fish that doesn't have one yet
(via `NeuralBrain.random`), which is how founders actually get their first brain (no special-cased
founder-brain logic in `World`'s constructor needed) and also makes a live `brain.mode` change
mid-run (e.g. Milestone 8's World Controls-style live config editing) safe rather than crashing on
a `null` brain.

Brain weights do *not* factor into `GeneticDistance`, mate compatibility, or species clustering —
those all stay registry-genome-only (SPEC.md §5.2 explicitly scopes distance "over registry
genes"). Two fish with wildly different "personalities" (brain weights) but identical registry
genomes are still fully compatible mates and the same species under the current scheme; see
`docs/DECISIONS.md`.

## A serializable RNG (SPEC.md §3.3/§9, Milestone 10)

`com.fishsim.sim.rng.Rng` no longer wraps `java.util.SplittableRandom`. It's now a single-state
SplitMix64 generator implemented directly in `sim` — the same finalizer constants `World.mix()`
already used for state hashing, reused here for consistency — specifically because
`SplittableRandom` exposes no way to read or restore its internal state, and SPEC.md §9's save/load
requires exactly that ("save ... RNG state to a file" / "loading a save and continuing must produce
the same results as never having saved"). `Rng.captureState()`/`Rng.fromState(RngState)` expose a
plain, Gson-serializable snapshot (including the cached Box-Muller spare gaussian, so a save/load
boundary landing mid-pair doesn't lose it and diverge afterward). `Rng`'s full public API (`nextInt`,
`nextDouble`, `nextGaussian`, `split`, ...) is unchanged, so this was a zero-call-site-change swap
everywhere else in `sim` — verified by the pre-existing `sim:test` suite (110+ tests, including the
RNG-sequence-sensitive `WorldSelectionTest`) passing unmodified after the swap. See
`docs/DECISIONS.md` for why `split()` doesn't need `SplittableRandom`'s own per-stream-gamma
technique to be safe here.

## Save/load (SPEC.md §9, Milestone 10)

`World.save(Path)`/`World.load(Path)` persist and reconstruct **full** world state — distinct from
Milestone 8's `WorldSnapshot` (an in-memory, UI-facing "rewind for a video take" feature that
explicitly does *not* preserve RNG state, fish identity, or wander heading; see its class doc).
`WorldSave` is the Gson-serialized DTO: config, tick, state hash, `Rng.RngState`, every fish's full
state (position, velocity, **wander angle** — easy to forget, and the actual bug that first broke
this feature's determinism test, see `docs/DECISIONS.md` — energy, age, genome, lineage, species,
kill/children counts, neural brain if any, and its own `fishId`), the algae grid, barrier toggle
states, species history (`SpeciesTracker.restoreFrom`), and the event scheduler's accumulated
climate shift + event log.

Gson (de)serializes `Genome`, `NeuralBrain`, `Species`, `SpeciesEvent`, and `EnvironmentalEvent`
directly as fields of `WorldSave` — none of them expose a public no-arg constructor, but Gson's
documented default behavior for such a type (no registered `InstanceCreator`) is to allocate the
instance without invoking any constructor at all (via `sun.misc.Unsafe`) and populate fields via
reflection. This is safe here specifically because none of those classes have constructor-enforced
invariants beyond "these are the field values." `SpeciesTracker.restoreFrom(...)`/
`EventScheduler.restoreFrom(...)` accept the deserialized objects directly — `WorldSave` itself
lives in `sim.world`, outside `sim.species`'s package boundary, so it can't construct a `Species`
itself, but it doesn't need to: Gson already built valid instances, and `restoreFrom` just stores
the references.

Verified by `WorldSaveTest`'s `loadingASaveAndContinuingMatchesNeverHavingSavedAtAll`: run 300
ticks straight, compare against 150 ticks + save + load + 150 more ticks, from the same seed — the
final `stateHash()` must match exactly, the literal SPEC.md §11 requirement ("identical seed +
config -> identical state hash after N ticks, including across save/load").

`HeadlessRunner` is the actual save/load-aware launcher (`World` itself stays filesystem-agnostic,
SPEC.md §3.1): `--load <path>` resumes from a save instead of `--config` (mutually exclusive with
`--seed`, since the save's own RNG state is authoritative); every run writes `save.json` into
`--out` at the end, so `--load runs/.../save.json` always works without a separate flag; and
`config.autosaveIntervalTicks` (if positive) writes a rolling `autosave.json` at that interval.

## Environmental events (SPEC.md §4.9, Milestone 10)

`com.fishsim.sim.events.EventScheduler.apply(...)` runs first in `World.step()`, before anything
tick-dependent: it computes a combined temperature offset (seasonal `sin` cycle + accumulated
climate shift) and food-growth multiplier (seasonal cycle × any active scripted food boom/crash),
then hands both to `Environment.setGlobalTemperatureOffset`/`setGlobalGrowthMultiplier` — new
mutable fields on `Environment`, defaulting to the neutral values (0, 1.0), that `temperatureAt`/
`algaeGrowthMultiplierAt` fold in on top of each biome's own static values. `FishSystem`/
`AlgaeGrid` call those same two methods exactly as before Milestone 10 and don't know events exist
at all — the whole feature is additive by construction, not just by testing (any config that never
sets `events.*` gets `Environment` fields that never move from their neutral defaults).

A `DISASTER`-type scripted event is the one exception to "everything flows through Environment": it
directly calls `FishPopulation.remove` (backward-iteration-safe, same swap-remove pattern as
ordinary death handling) for every fish inside its rectangle, and `AlgaeGrid.setEnergyAt(..., 0)`
(the same snapshot/restore-only escape hatch `WorldSnapshot`/`WorldSave` already use) for every
cell inside it — "a disaster that wipes a region" destroys energy outright rather than routing it
to detritus, a deliberate choice (see `docs/DECISIONS.md`).

Entirely deterministic — every input is the tick counter and config, never `Rng` — so enabling
events never perturbs the simulation's one random stream, the same reasoning `SpeciesNamer`'s
hue-stepping already relies on (SPEC.md §3.3).

## Profiler (SPEC.md §10, Milestone 10)

`com.fishsim.sim.profiling.TickProfiler` is a primitive-array per-`Phase` timer (`EVENTS`,
`ECOLOGY`, `FISH_MOVEMENT`, `REPRODUCTION`, `PREDATION`, `SPECIATION`, `RENDERING`) — no boxing, no
per-tick allocation, since SPEC.md §10's own "avoid per-tick allocations in hot paths" applies to
the profiler measuring the sim just as much as to the sim itself. `World` owns one instance and
constructor-injects it into `FishSystem` (a one-time wire-up, not a `step()` parameter, so this
added zero call-site changes to `FishSystem.step()`'s already-long parameter list — every one of
Milestone 9's 23 existing `new FishSystem(...)` call sites kept working via a delegating
convenience constructor). `FishSystem` records its own `FISH_MOVEMENT`/`REPRODUCTION`/`PREDATION`
phases into that shared instance; `World.step()` records `EVENTS`/`ECOLOGY`/`SPECIATION` around its
own calls. `core`'s `FishSimApp` records `RENDERING` around its own render call and reads the same
`world.getProfiler()` — one profiler, sim and rendering phases together.

SPEC.md's phase list ("sensing, behavior, physics, ecology, speciation, rendering") is finer than
what actually exists as separate method calls: sensing/behavior/physics are fused into one
per-fish loop (`FishSystem.stepOneFish`) rather than three separate passes, so `FISH_MOVEMENT`
covers all three together — see `Phase`'s own doc for why splitting that loop into three timed
sub-phases wasn't done (the instrumentation overhead of `System.nanoTime()` calls inside the hot
per-fish loop would itself become measurable at population scale). `HeadlessRunner`'s `summary.txt`
reports every phase's smoothed average; `core`'s HUD has a toggleable (F6) text overlay doing the
same — a text readout, not a graphical bar chart, given this session's established UI-verification
limitations (see `docs/DECISIONS.md`).

## Schooling: cohesion and alignment genes (SPEC.md §4.6 Stage 1, Milestone 11)

SPEC.md §4.6 Stage 1 names "school (cohesion/alignment/separation)" as one steering behavior, but
only separation ever existed as gene-independent, always-on Stage 1 behavior — cohesion first
appeared as a Milestone 9 brain-only feature (HYBRID mode's "schooling urge" output), with no
Stage-1 equivalent for `STEERING` mode at all, and no alignment anywhere. Milestone 11 adds the
first two genes in SPEC.md §5.3's "Behavior" category (`schoolingCohesion`, `schoolingAlignment` —
wander/seek-food/separation are still uniform `FishConfig` weights, not per-fish genes, unchanged)
to fill that gap.

`FishSystem.schoolingVectors(int i, FishPopulation fish, double radius)` is the shared computation
(refactored from Milestone 9's HYBRID-only `schoolingCohesion` method, generalized to also compute
an alignment vector): one spatial-hash query at `radius`, returning two unit vectors — `[0,1]`
toward the same-species neighbor centroid (cohesion), `[2,3]` toward the neighbors' average
heading (alignment). Two call sites share it:

- **Stage 1 steering** (`STEERING`/`HYBRID` modes, inside `stepOneFish`'s `!neural` block, right
  after wander/seek-food): `schoolingCohesion`/`schoolingAlignment` gene values scale the two
  vectors, added to the steering accumulator. Gated behind `cohesionGene > 0 || alignmentGene > 0`
  — since both genes default to `0`, a population that hasn't evolved schooling never even runs
  the query, so this costs nothing extra until something actually evolves it (the same
  cost-scales-with-adoption principle Milestone 10's hunt-candidate cap uses, deliberately not the
  always-run-then-multiply-by-zero alternative, to avoid widening the always-run per-tick query
  set).
- **HYBRID's brain modulation** (unchanged in effect, just now calling the generalized method):
  the brain's single "schooling urge" output still only drives an *additional* cohesion pull (no
  alignment component — the brain has one schooling output, not two) at `brainConfig.senseRadius`,
  layered on top of whatever the genes already contributed in the same tick.

Both new genes default to `0` (no pull) — deliberately, and not just as "a reasonable starting
value": `GeneticDistance` sums over every registered gene, and past milestones (7 most notably)
found that adding a gene with a *non-zero, differs-per-scenario* default can silently shift
existing mate-compatibility/species-clustering test thresholds enough to break them (registry size
directly affects distance). Two genes that default to the *same* value (`0`) for every genome that
doesn't explicitly override them contribute exactly zero to pairwise distance between such
genomes — confirmed empirically, not just reasoned: the full pre-existing `sim:test` suite passed
unmodified after registering both genes, no re-tuning needed (contrast with Milestone 7's
entry, where that same category of change *did* require re-tuning).
