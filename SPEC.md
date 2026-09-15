# Fish Evolution Simulator — Design Spec

> Instructions for Claude Code. Read this whole document before writing code. Treat it as the source of truth for goals and architecture, but use your judgment on implementation details. Where this spec says "starting point" or "open-ended," you are expected to extend it.

---

## 1. Vision

A 2D top-down (or side-view, see §5.1) aquatic ecosystem where fish carry genomes, compete for food, hunt and flee, reproduce with mutation, and diverge into distinct species over thousands of generations. Nothing about species, predators, or strategies is hardcoded: they should **emerge** from genetics, energy economics, and environmental pressure.

Primary goals, in priority order:

1. **Believable emergent evolution.** Predators, prey, schooling, camouflage, and speciation arise from selection, not scripting.
2. **Performance.** Thousands of fish at real-time speed, and a fast-forward mode that simulates many generations quickly.
3. **Observability.** Rich visualization of what is evolving and why: graphs, inspector, family tree. This is also video content, so it should look good.
4. **Reproducibility.** The same seed and config always produce the same run.
5. **Extensibility.** Adding a new gene, sense, or environment feature should be a small, contained change.

---

## 2. Tech Stack

- **Language:** Java 17+ (LTS).
- **Framework:** LibGDX, generated with **gdx-liftoff** (the current official project generator). Desktop target via the LWJGL3 backend.
- **Build:** Gradle (wrapper committed).
- **UI:** Scene2D, optionally with VisUI for nicer widgets.
- **Testing:** JUnit 5.
- **Serialization:** JSON for configs and saves (a compact binary save format is acceptable later for large worlds).
- **ECS:** Not required. A data-oriented design with pooled entities is preferred. Artemis-odb is acceptable if you judge it clearly beneficial.

Use the latest stable versions of all dependencies. Do not add dependencies without a clear reason.

---

## 3. Architecture

### 3.1 Hard rule: simulation is separate from rendering

The simulation must have **zero dependency on LibGDX**. It is pure Java that can run in a unit test, a CLI tool, or behind the renderer.

```
project/
├── sim/        Pure Java. World, fish, genome, ecology, speciation, stats. No LibGDX imports.
├── core/       LibGDX rendering, camera, input, UI. Reads sim state; never mutates it except via commands.
├── lwjgl3/     Desktop launcher.
├── headless/   CLI runner for fast, graphics-free experiments.
└── configs/    JSON world/config presets.
```

The renderer interacts with the simulation only through a narrow API: read-only state access plus a command queue (spawn fish, change speed, toggle barrier, etc.). Commands are applied at tick boundaries.

### 3.2 Fixed timestep

- The simulation advances in fixed ticks (e.g. 1 tick = 1/30 simulated second). Rendering interpolates or simply draws the latest state.
- Time controls: pause, step one tick, 1×, 2×, 5×, 10×, and **Max** (run as many ticks as possible, render occasionally).
- Headless mode runs ticks in a tight loop with no rendering.

### 3.3 Determinism

- One seeded RNG owned by the world (use a fast, well-defined generator like SplittableRandom or xoroshiro; do not use `Math.random()`).
- Iteration order must be stable (no iterating over HashMaps/HashSets in simulation logic where order affects results).
- If multithreading is added later, it must preserve determinism (e.g. deterministic chunk partitioning with ordered merge). Single-threaded is fine for v1.
- Test: running the same seed + config twice for N ticks yields identical state hashes.

### 3.4 Configuration

All tunable numbers (mutation rates, energy costs, food growth, world size, thresholds) live in JSON config files, not magic numbers in code. Provide at least a `default.json` and document every field.

---

## 4. Core Simulation

### 4.1 Energy economy (the heart of everything)

Every fish has an energy store. **Every trait and action costs energy.** This is what creates tradeoffs and therefore interesting evolution.

- **Basal metabolism** scales with body mass, roughly `mass^0.75` (Kleiber's law), times the metabolism gene.
- **Movement cost** scales with speed², mass, and drag (body shape).
- **Sensing cost** scales with vision range, field of view, and other sense investments.
- **Growth** converts energy into body mass until adult size.
- **Reproduction** spends energy on offspring (egg energy × clutch size).
- **Death** occurs at zero energy, max age, or being eaten.

Energy should be approximately **conserved** across the system: food grows from environmental input (light/nutrients), fish eat it, corpses and waste return nutrients. Add a debug stat showing total system energy so imbalances are visible.

### 4.2 Food and environment resources

Starting point (extend as useful):

- **Algae/plankton:** grows on a grid, faster in high-light regions, spreads to neighbors, capped per cell.
- **Detritus:** corpses and waste decay into edible detritus and then into nutrients that boost plant growth.
- **Different food types** per region (e.g. soft algae vs hard-shelled food requiring jaw strength) to drive diet specialization.

### 4.3 Fish movement and physics

- Position, velocity, heading. Simple drag-based physics.
- Max speed and acceleration derived from genes (fin size, body shape, size, muscle).
- Collisions with world walls and barriers. Fish-fish collisions can be soft separation only.

### 4.4 Spatial partitioning (required)

- Uniform grid / spatial hash for fish and food lookups. Cell size roughly equal to typical sensing range.
- **Never do all-pairs checks.** Sensing, predation, mating, and schooling queries all go through the grid.
- Reuse query result buffers; avoid allocating in the per-tick hot path.

### 4.5 Senses (inputs to behavior)

Each fish perceives only what its genes allow:

- **Vision:** range + field-of-view cone. Detection chance reduced by target camouflage (§4.8).
- **Lateral line:** short range, 360°, detects movement regardless of light or camouflage.
- **Smell:** detects food/corpses at longer range with low directional precision.
- Light level in the environment scales vision effectiveness.

### 4.6 Behavior

Implement in two stages:

**Stage 1 — gene-weighted steering behaviors.** Each fish combines steering forces weighted by behavior genes: seek food, flee threats, pursue prey, seek mates, school (cohesion/alignment/separation), wander, seek preferred depth/temperature, return to territory. This is readable, debuggable, and evolves well.

**Stage 2 — evolvable neural brains (optional toggle).** Small fixed-topology feedforward network whose weights are genes. Suggested inputs: direction/distance to nearest food, threat, prey, mate, same-species neighbor; own energy; local temperature, light, depth; age; an internal oscillator. Suggested outputs: turn, thrust, attack/eat, mate readiness, schooling urge. NEAT-style topology evolution is a possible later extension.

The config should allow choosing steering, neural, or hybrid (steering with NN modulation).

### 4.7 Reproduction and inheritance

- Fish reproduce when mature, above an energy threshold, and (for sexual reproduction) near a willing, compatible mate.
- **Sexual reproduction:** uniform or blended crossover of parent genomes, then mutation.
- **Asexual reproduction:** clone + mutation. Reproduction mode can itself be a gene or a config option.
- **Mutation:** each gene mutates with probability `mutationRate`, adding Gaussian noise scaled by that gene's `mutationScale`, clamped to its range. Rare large mutations (e.g. 1% of mutations at 5× scale) help escape local optima.
- **Mate choice:** fish prefer mates matching their mate-preference genes (e.g. color). This assortative mating is critical for sympatric speciation.
- **Compatibility:** mating fails (or produces low-fitness offspring) if parents' genetic distance exceeds a threshold. This is what makes species real rather than just visual clusters.
- Eggs are world entities that can be eaten before hatching.
- Every fish records parent IDs, generation number, and species ID at birth.

### 4.8 Predation

**Predators are not a separate class.** Any fish can eat another fish if its genes allow:

- The **diet gene** (continuous herbivore ↔ carnivore) sets digestion efficiency for plant vs meat. Generalists are mediocre at both.
- An attack is possible if prey size ≤ attacker mouth size ratio × attacker size.
- **Catch success** depends on relative speed, attacker jaw strength vs prey armor, prey spines (can injure or deter), and prey toxicity (attacker takes damage, learns or evolves avoidance).
- **Camouflage:** detection probability depends on the contrast between prey color/pattern and the local background color of the region. Bright warning colors plus toxicity should be able to evolve (aposematism).
- Energy gained from eating = prey's stored energy + body mass value × meat digestion efficiency.
- Cannibalism of own species can be allowed but penalized via config.

Provide an optional "seed predators" preset that spawns initial carnivore-leaning genomes, but the default run should be able to evolve predation on its own.

### 4.9 Environment and divergent evolution

Divergence requires **different pressures in different places** plus **restricted gene flow**. The world map should support:

- **Regions/biomes** with properties: temperature, light, depth, current strength and direction, food type and growth rate, background color (for camouflage).
- Example biomes (starting point): sunlit shallows, kelp forest, open water, deep dark trench, cold current, coral reef, murky river mouth.
- **Barriers:** rock walls separating regions, with configurable gaps. Barriers can be toggled at runtime to create **vicariance events** (split a population, let it diverge, reconnect it, watch what happens).
- **Gradients:** smooth temperature/light gradients enable clinal variation and parapatric speciation.
- **Environmental events (optional):** seasons, food booms/crashes, gradual climate shift, disasters that wipe a region. Each should be togglable and scriptable from config.
- A **map editor** or a simple JSON/image-based map format (e.g. a PNG where colors map to biomes) so new worlds are easy to make.

---

## 5. Genetics

### 5.1 Genome representation

- A genome is an array of `float` values, one per gene, indexed via a **gene registry**.
- Each registry entry defines: `id`, `displayName`, `category`, `min`, `max`, `default`, `mutationScale`, and a short `description`.
- Adding a gene should require only: a registry entry, the code that expresses it, and its energy cost/tradeoff. The inspector and stats systems should pick new genes up automatically from the registry.
- Start **haploid**. Diploid genomes with dominance are a possible later extension; design the registry so this can be added without rewriting everything.
- Genes controlling neural weights (if neural brains are enabled) live in a separate variable-length section of the genome.

### 5.2 Genetic distance

- Distance = weighted, range-normalized Euclidean distance over registry genes (each gene normalized by its `max - min`). Weights are configurable so that, for example, color counts less than diet.
- Used for mate compatibility and speciation.

### 5.3 Gene list (starting point, open-ended)

**This list is not exhaustive.** Claude Code should add, merge, or remove genes when it improves the simulation. Rules for every gene:

1. It must have a registry entry with sensible range and mutation scale.
2. It must visibly or measurably affect the fish.
3. It must have a **cost or tradeoff**. A gene with no downside will simply max out and become boring.
4. It must be documented in `docs/GENES.md` with what it does and what it costs.

#### Morphology

| Gene | Effect | Tradeoff |
|---|---|---|
| Body length | Adult size; bigger fish eat more kinds of prey and are harder to eat | Higher basal metabolism, needs more food, slower maturity |
| Body depth ratio | Tall body = better turning, harder to swallow | More drag, lower top speed |
| Tail (caudal) fin size | Top speed and acceleration | Energy cost, slight visibility increase |
| Pectoral fin size | Turning and hovering precision | Drag |
| Mouth size | Max prey size, food intake rate | Energy to maintain, less efficient on tiny food |
| Jaw strength | Crush hard food and armored prey | Mass and metabolic cost |
| Eye size | Vision range and low-light performance | Energy cost, eyes are a vulnerability (optional) |
| Armor / scale thickness | Reduces catch success of predators | Heavier, slower, higher movement cost |
| Spines | Injures or deters predators | Energy cost, slows swimming |
| Body hue | Color (camouflage, signaling, mate choice) | Contrast with background affects detection |
| Body saturation / brightness | Signal strength | Brighter = more visible to predators |
| Pattern type | Stripes, spots, solid, countershaded (discrete via ranges) | Varies by background |
| Pattern contrast | Disruptive camouflage or warning signal | Visibility |

#### Physiology

| Gene | Effect | Tradeoff |
|---|---|---|
| Metabolism rate | Faster energy use, faster growth and movement | Starves quickly when food is scarce |
| Fat storage capacity | Survives famine | Heavier, slower |
| Optimal temperature | Preferred temperature | Penalty increases with distance from optimum |
| Temperature tolerance range | Survives wider temperature range | Lower peak efficiency |
| Depth/pressure tolerance | Access to deep regions | Cost in shallow regions |
| Low-light adaptation | Better senses in dark regions | Worse in bright regions (glare) |
| Lifespan | Max age | Longer life slows generational turnover; aging reduces performance |
| Growth rate | Reach adult size faster | Higher energy demand while young |
| Maturity age / size | When reproduction starts | Early = more generations, weaker parents |
| Toxicity | Damages attackers | Significant energy cost |
| Regeneration | Recovers from injuries | Energy cost |
| Bioluminescence | Lure prey or signal mates in darkness | Visible to predators, energy cost |

#### Senses

| Gene | Effect | Tradeoff |
|---|---|---|
| Vision range | Detect things farther away | Energy cost |
| Field of view | Wider awareness | Lower acuity/range at the edges |
| Lateral line sensitivity | Detect nearby movement in any light | Energy cost |
| Smell sensitivity | Find food/corpses at long range | Imprecise direction |
| Color discrimination | See through camouflage, judge mate colors | Energy cost |

#### Diet

| Gene | Effect | Tradeoff |
|---|---|---|
| Diet position | 0 = herbivore, 1 = carnivore | Sets plant vs meat digestion efficiency |
| Digestive efficiency | Energy extracted per bite | Slower digestion (can't eat again as soon) |
| Scavenging preference | Eats corpses/detritus | Lower-quality food |
| Prey size preference | Target small vs large prey | Specialization |

#### Behavior (used by steering system; weights for neural brains are separate)

| Gene | Effect | Tradeoff |
|---|---|---|
| Aggression | Likelihood to attack/chase | Energy spent, injury risk |
| Boldness | Tolerance of nearby threats before fleeing | Bold fish eat more but die more |
| Flee distance | How early to flee | Too early wastes feeding time |
| Schooling cohesion | Pull toward same-species neighbors | Competition for food within the school |
| Schooling alignment | Match neighbors' heading | Less individual flexibility |
| Separation distance | Personal space | — |
| Exploration / wander | Explores new areas | Energy, leaves safety |
| Territoriality | Defends a home area | Fights cost energy |
| Hunting style | Ambush (wait) vs pursuit (chase) | Ambush needs camouflage; pursuit needs speed |
| Preferred depth | Where the fish tends to stay | Environment-dependent |
| Activity cycle | Diurnal vs nocturnal (needs day/night cycle) | Matches or mismatches sense genes |
| Parental care | Guards eggs, raising survival | Parent can't feed while guarding |

#### Reproduction

| Gene | Effect | Tradeoff |
|---|---|---|
| Clutch size | Offspring per event | Less energy per offspring |
| Egg energy | Offspring start stronger | Fewer eggs |
| Reproduction energy threshold | How well-fed before breeding | Low = breeds often but weakly |
| Mate preference hue | Preferred mate color | Fewer acceptable mates |
| Mate preference strength | Pickiness | Mating delays |
| Mutation rate modifier | Evolvable mutation rate | Too high = offspring defects |
| Sexual vs asexual tendency | Reproduction mode | Asexual = fast, less variation |

**Ideas for Claude Code to consider adding:** electroreception, venom vs passive toxicity, sex/two-sex system with sexual dimorphism, ink/burst escape, burrowing, mimicry of another species' colors, cleaner-fish symbiosis, air breathing for low-oxygen zones, schooling signal patterns, courtship displays, migration instinct, sleep, and anything else that creates interesting tradeoffs.

**User request (2026-09-15), for Milestone 6 (Predation):** predators should develop color preferences for what they target — a `preyColorPreference` gene on the predator side, mirroring the existing mate-preference-hue mechanic (§5.3 Reproduction) but for prey detection/targeting instead of mate choice. This preference should drift over time via the same ordinary mutation mechanism every other gene uses (§4.7) — no hardcoded "track the most abundant prey color" rule. The tracking-abundance behavior should fall out on its own: predators whose preference happens to match whatever prey color is currently common eat better and out-reproduce predators whose preference doesn't, so the *population's* preference drifts toward abundant prey colors as a selection outcome, not a scripted one. That in turn should create real search-image / frequency-dependent selection pressure on prey: a rare or novel hue becomes safer purely because fewer predators' preferences happen to match it yet, reinforcing camouflage/mimicry/aposematism dynamics (§4.8) with a genuine predator-prey coevolutionary feedback loop instead of a fixed detection formula.

---

## 6. Speciation and Phylogeny

- Every N ticks (configurable), cluster the living population by genetic distance (e.g. a simple threshold-based clustering against species representatives, similar to NEAT speciation).
- **Species identity persists** across checks: match new clusters to existing species by nearest representative/centroid. A cluster that drifts beyond threshold from its parent species becomes a new species with a recorded parent species.
- Record a **phylogenetic tree**: species ID, parent species, birth tick, extinction tick, peak population, representative genome snapshots over time.
- Auto-generate species names (e.g. procedural pseudo-Latin two-word names) and a stable species color for overlays.
- Log notable events: new species, extinction, first carnivore lineage, population crash, barrier-caused divergence.

---

## 7. Rendering and UI

### 7.1 Fish rendering

- Draw fish **procedurally from their genes**: body shape from length/depth, tail and fin sizes, mouth, eye size, spines, color, and pattern. Two fish with different genomes should look different at a glance.
- Swimming animation (tail sway scaling with speed).
- Level of detail: full procedural drawing when zoomed in; simple colored shapes/sprites when zoomed out or at very high counts. Cache generated fish textures per genome where practical.
- Environment rendering: biome colors, food density, barriers, light/depth shading, optional water caustics for polish.

### 7.2 Camera and controls

- Pan, zoom, click to select a fish, follow selected fish.
- Time controls from §3.2 with keyboard shortcuts.
- Toggle overlays: natural colors, species colors, diet (green→red), temperature map, food density, vision cones, spatial grid (debug).

### 7.3 Panels

- **Inspector:** selected fish's full genome (auto-generated from the registry, with bars showing value in range), energy, age, generation, species, parents, children count, kills, current behavior state. Buttons: follow, view lineage, clone, kill.
- **Population graph:** population per species over time (stacked area), plus total fish, food, and system energy.
- **Trait graph:** average and spread of any selected gene over time, optionally per species.
- **Histogram:** distribution of a gene across the current population (shows bimodal splits during divergence).
- **Phylogenetic tree view:** species tree with branch lengths by time, colored by species, click to inspect representative genome.
- **Event log:** notable events from §6.
- **World controls:** toggle barriers, trigger events, spawn fish with custom genes, adjust key config values live.

### 7.4 Video-friendly features

- Hide-UI mode for clean footage.
- Cinematic camera (smooth follow, slow pans).
- Screenshot key, and optional frame export for timelapses.
- Snapshot/restore so an interesting moment can be replayed and recorded again.

---

## 8. Headless Runner

A CLI in the `headless` module:

```
./gradlew :headless:run --args="--config configs/default.json --seed 42 --ticks 500000 --out runs/run42"
```

Outputs:

- `stats.csv`: per-interval population, species count, food, total energy, mean/stddev of each gene.
- `species.json`: phylogenetic tree and species summaries.
- `events.log`: notable events.
- `summary.txt`: short human-readable summary (final population, species count, extinctions, dominant diet types, simulation speed in ticks/sec).
- Optional final save file that can be opened in the desktop app.

**Claude Code should use this runner to verify its own changes**: after significant changes, run a headless experiment and check that the population survives, speciation occurs, and performance hasn't regressed.

---

## 9. Save / Load

- Save full world state (all entities, genomes, RNG state, tick, species history, config) to a file.
- Loading a save and continuing must produce the same results as never having saved (determinism test).
- Autosave option at intervals.

---

## 10. Performance Targets

- Desktop real-time: at least **5,000 fish** at 30 ticks/sec with rendering on a mid-range PC.
- Headless: as fast as possible; report ticks/sec in the summary.
- Avoid per-tick allocations in hot paths (pool entities, reuse buffers, primitive arrays over boxed collections).
- Add a lightweight profiler overlay showing time spent in sensing, behavior, physics, ecology, speciation, and rendering.
- Consider struct-of-arrays storage for fish if profiling shows object overhead matters.

---

## 11. Testing

Unit tests (JUnit 5) for at least:

- Mutation stays within gene ranges; mutation distribution is correct.
- Crossover produces valid genomes.
- Genetic distance is symmetric, zero for identical genomes, and normalized.
- Spatial hash queries return exactly the same results as a brute-force check on random data.
- Energy accounting: no energy is created from nothing in a closed test scenario.
- Determinism: identical seed + config → identical state hash after N ticks, including across save/load.
- Speciation: synthetic populations with two clearly separated gene clusters are detected as two species.

Integration checks via the headless runner:

- Default config: population does not go extinct or explode unboundedly over a long run.
- Barrier experiment preset: two separated populations diverge measurably.

---

## 12. Development Milestones

Build in this order. Each milestone must compile, pass tests, and (from milestone 2 onward) complete a headless run before moving on. Commit at the end of each milestone.

1. **Skeleton.** gdx-liftoff project with `sim`, `core`, `lwjgl3`, `headless` modules. Fixed timestep loop, seeded RNG, config loading, empty world rendering, camera controls.
2. **Food and movement.** Algae grid, fish that wander and eat, energy and death. Spatial hash.
3. **Genetics.** Gene registry, genome, asexual reproduction with mutation, procedural fish drawing from a few genes. Headless stats output.
4. **Tradeoffs.** Full energy cost model tied to genes. Verify selection actually changes gene averages over time.
5. **Environment.** Biomes, gradients, barriers, map format.
6. **Predation.** Diet gene, attacks, armor/spines/toxicity, camouflage, corpses and detritus.
7. **Sexual reproduction and speciation.** Mate choice, compatibility, species clustering, phylogeny recording.
8. **UI.** Inspector, graphs, histogram, phylogenetic tree, overlays, event log.
9. **Neural brains.** Optional evolvable NN behavior mode.
10. **Save/load, events, and polish.** Snapshots, environmental events, video features, performance pass.
11. **Open-ended expansion.** New genes, senses, and mechanics from §5.3 and beyond.

---

## 13. Coding Conventions

- Clear package structure (`sim.world`, `sim.fish`, `sim.genetics`, `sim.ecology`, `sim.species`, `sim.stats`, etc.).
- Small, focused classes. Comment the *why* of non-obvious formulas, especially energy and fitness math.
- No magic numbers: tunables come from config; true constants are named.
- Keep `docs/` up to date: `ARCHITECTURE.md`, `GENES.md`, `CONFIG.md`.
- Prefer simple, readable solutions first; optimize where profiling shows need.
- When a design choice in this spec turns out to be a bad idea in practice, document why in `docs/DECISIONS.md` and do the better thing.
