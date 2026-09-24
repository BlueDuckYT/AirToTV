# Config

All tunable simulation numbers live in JSON config files (SPEC.md §3.4), loaded into
`com.fishsim.sim.config.SimConfig`. A config file may omit any field; omitted fields fall back
to the defaults below. `configs/default.json` is the baseline preset.

| Field | Type | Default | Meaning |
|---|---|---|---|
| `tickRate` | double | `30.0` | Simulated ticks per simulated second. The fixed timestep (SPEC.md §3.2); must be positive. |
| `worldWidth` | double | `1000.0` | World width in world units. |
| `worldHeight` | double | `1000.0` | World height in world units. |
| `seed` | long | `1` | Default RNG seed (SPEC.md §3.3), used unless something overrides it (e.g. the headless runner's `--seed` flag). |
| `maxTicksPerFrame` | int | `10` | Safety cap on how many ticks a single real-time frame will simulate, so a stalled frame (GC pause, debugger breakpoint) can't spiral into simulating forever trying to catch up. Does not apply to `MAX` speed mode, which is time-budgeted instead (see `docs/ARCHITECTURE.md`). |
| `historySampleIntervalTicks` | long | `20` | How often (ticks) `World`'s in-memory `PopulationHistory` samples for the live population/trait graphs (SPEC.md §7.3, Milestone 8). |
| `historyMaxSamples` | int | `3000` | Ring-buffer capacity for `PopulationHistory`; older samples are dropped once full, so memory stays bounded regardless of run length. |
| `autosaveIntervalTicks` | long | `0` | SPEC.md §9 "autosave option at intervals" — how often (ticks) `HeadlessRunner` writes `autosave.json` into `--out`. `0` disables it. `World` itself has no filesystem awareness (SPEC.md §3.1) and doesn't act on this directly. |

## `algae` (SPEC.md §4.2)

| Field | Type | Default | Meaning |
|---|---|---|---|
| `algae.cellSize` | double | `20.0` | Algae grid cell size in world units. |
| `algae.maxEnergyPerCell` | double | `10.0` | Energy cap per cell; growth approaches this asymptotically. |
| `algae.growthRate` | double | `0.05` | Energy a cell gains per tick, scaled down as it nears the cap (logistic-ish growth). Environmental input — this is where new energy legitimately enters the system (SPEC.md §4.1). |
| `algae.spreadRate` | double | `0.05` | Fraction of the energy difference between adjacent cells exchanged each tick ("spreads to neighbors"). Implemented as an exact energy-conserving flux (see `AlgaeGrid`), so it only redistributes, never creates. Kept within `[0, 0.25]` to avoid one tick's diffusion overshooting a neighbor's cap. `0` disables diffusion. |
| `algae.initialFillFraction` | double | `0.5` | Fraction of `maxEnergyPerCell` every cell starts with. |

## `fish` (SPEC.md §4.1, §4.3, §4.6 stage 1)

Body mass and metabolism rate are genome-driven (see `docs/GENES.md`); everything below is still
uniform across all fish.

| Field | Type | Default | Meaning |
|---|---|---|---|
| `fish.initialCount` | int | `200` | Fish spawned at world creation, at uniform-random positions. |
| `fish.founderGeneOverrides` | map (gene id -> float) | `{}` | Applied to founder fish only, not later generations (SPEC.md §4.8's "seed predators" preset — see `configs/seed-predators.json`). |
| `fish.maxPopulation` | int | `5000` | Hard cap: reproduction stops once this many fish are alive. A blunt safeguard against unbounded population growth (SPEC.md §11), not emergent carrying capacity — see `docs/DECISIONS.md`. |
| `fish.startingEnergy` | double | `5.0` | Energy each spawned fish starts with. |
| `fish.maxAgeTicks` | long | `30000` | Ticks a fish can live before dying of old age (1000 sim-seconds at the default tick rate). |
| `fish.maxSpeed` | double | `60.0` | Speed cap for a fish with the registry-default metabolismRate, world units/sim-second. Scaled per-fish by `metabolismRate / METABOLISM_RATE_DEFAULT` (Milestone 4 — see `docs/GENES.md`). |
| `fish.maxAcceleration` | double | `90.0` | Same idea as `maxSpeed`, for combined steering acceleration, world units/sim-second². |
| `fish.dragRetentionPerTick` | double | `0.96` | Fraction of velocity kept each tick after drag; `1` = no drag, `0` = stops instantly. |
| `fish.movementCostCoefficient` | double | `0.00008` | Movement cost per tick = `movementCostCoefficient * speed^2 * mass`. |
| `fish.reproductionScatterRadius` | double | `10.0` | How far (world units) a newborn is placed from its parent. |
| `fish.senseRadius` | double | `60.0` | How far (world units) a fish scans the algae grid for the richest nearby cell. |
| `fish.eatThreshold` | double | `1.0` | Minimum cell energy considered worth seeking out or eating. |
| `fish.eatRate` | double | `1.0` | Max energy a fish can strip from its current cell per tick, per unit of `mass^0.75` (Milestone 4 — a bigger `bodyLength` raises this ceiling, same scaling as basal metabolism). |
| `fish.digestionEfficiency` | double | `0.7` | Fraction of eaten energy actually retained; the rest is digestion loss (not created energy). |
| `fish.separationRadius` | double | `15.0` | Personal-space radius for the soft fish-fish separation steering force. |
| `fish.spatialCellSize` | double | `60.0` | Spatial hash cell size for fish neighbor queries (SPEC.md §4.4); should cover the largest interaction radius in use. |
| `fish.wanderWeight` | double | `30.0` | Steering weight for the wander behavior. |
| `fish.wanderJitter` | double | `0.15` | Std. dev. (radians) of the per-tick random walk applied to each fish's wander heading. Kept small relative to the drag relaxation time — see `docs/DECISIONS.md`. |
| `fish.seekFoodWeight` | double | `50.0` | Steering weight for heading toward nearby food. |
| `fish.separationWeight` | double | `100.0` | Steering weight for the fish-fish separation force. |
| `fish.schoolingRadius` | double | `60.0` | How far (world units) a fish senses same-species neighbors for schooling (SPEC.md §4.6 Stage 1, Milestone 11) — separate from and typically larger than `separationRadius` (personal space) and `senseRadius` (food). |
| `fish.schoolingCohesionWeight` | double | `40.0` | Steering weight for the `schoolingCohesion` gene's pull toward the neighbor centroid. `STEERING`/`HYBRID` only — gated behind a non-zero gene value, so a population that hasn't evolved schooling pays no extra query cost. |
| `fish.schoolingAlignmentWeight` | double | `30.0` | Steering weight for the `schoolingAlignment` gene's pull toward the neighbors' average heading. Same gating as above. |
| `fish.maturityAgeCostCoefficient` | double | `0.05` | The `maturityAge` gene's permanent metabolic tax (SPEC.md §5.3, Milestone 12) = this / `(maturityAge + maturityAgeCostFloor)`. |
| `fish.maturityAgeCostFloor` | double | `50.0` | Added to `maturityAge` before dividing, so a gene value of `0` (the default) doesn't divide by zero. |
| `fish.visionRangeCostCoefficient` | double | `0.15` | Energy/tick tax per unit the `visionRange` gene (SPEC.md §5.3, Milestone 13) sits above its neutral default of `1.0`. Staying at or below the default costs nothing. |
| `fish.fleeWeight` | double | `70.0` | Steering weight for fleeing directly away from a detected threat (`fleeDistance` gene, SPEC.md §5.3, Milestone 14). `STEERING`/`HYBRID` only, gated behind a non-zero gene value. Stronger than `wanderWeight`/`seekFoodWeight`, representing urgent evasive action. |
| `fish.preferredDepthWeight` | double | `15.0` | Constant-magnitude steering weight pulling toward `preferredDepth * worldHeight` (SPEC.md §5.3, Milestone 18). `STEERING`/`HYBRID` only, always active (no "off" gene value). Deliberately weaker than `seekFoodWeight`, so hunger still wins out over a depth preference. |
| `fish.territorialPushWeight` | double | `150.0` | Extra repulsion strength (same units/formula as `separationWeight`) against same-species neighbors, scaled by the `territoriality` gene (SPEC.md §5.3, Milestone 19). |
| `fish.territorialFightEnergyCost` | double | `0.2` | Energy cost charged once per tick a `territoriality > 0` fish actually has a same-species neighbor within `separationRadius`, scaled by the gene's own value. |
| `fish.huntingPursuitWeight` | double | `40.0` | Steering weight for pursuing the nearest catchable candidate within `huntRadius` (SPEC.md §5.3, Milestone 20), scaled by the `huntingStyle` gene. |
| `fish.activityCycleCostCoefficient` | double | `0.05` | Energy/tick tax per unit of mismatch between the `activityCycle` gene and the current light level at this fish's position (SPEC.md §5.3, Milestone 21). |
| `fish.parentalCareEnergyBonusPerOffspring` | double | `3.0` | Extra starting energy per offspring, on top of `eggEnergy`, scaled by the `parentalCare` gene (SPEC.md §5.3, Milestone 22). |
| `fish.parentalCareGuardingCost` | double | `1.0` | One-time energy cost paid by the parent per reproduction event (not per offspring), scaled by the `parentalCare` gene. |
| `fish.colorDiscriminationCostCoefficient` | double | `0.1` | Energy/tick tax per unit `colorDiscrimination` sits above its neutral default of `1.0` (SPEC.md §5.3, Milestone 23). Staying at or below the default costs nothing. |
| `fish.lateralLineRadiusBonus` | double | `60.0` | World units of extra flee-detection radius per unit of `lateralLineSensitivity` (SPEC.md §5.3, Milestone 24), added onto `fleeDistance`. |
| `fish.lateralLineUpkeepCoefficient` | double | `0.002` | Energy/tick upkeep per unit of `lateralLineSensitivity`, whether or not it detects anything this tick. |
| `fish.fieldOfViewAcuityBonus` | double | `0.5` | Detection-range bonus a narrower `fieldOfView` receives, at `fieldOfView=0` (SPEC.md §5.3, Milestone 25): `effectiveRadius = baseRadius × (1 + this × (1 - fieldOfView))`. |
| `fish.growthDurationTicks` | long | `0` | Ticks a fish spends "growing" before `growthRate`'s youth tax fades to `0` (SPEC.md §5.3, Milestone 26). `0` disables the mechanic entirely — this simulation has no actual size-over-time growth model to pair it with. |
| `fish.growthCostCoefficient` | double | `0.05` | Energy/tick tax at age `0`, fading linearly to `0` as a fish finishes its `(growthDurationTicks / growthRate)` growth period. No-op while `growthDurationTicks` is `0`. |
| `fish.temperaturePenaltyCoefficient` | double | `0.002` | Energy/tick per (degrees beyond `temperatureTolerance`)². See the `optimalTemperature`/`temperatureTolerance` genes, `docs/GENES.md`. |
| `fish.temperatureToleranceCostCoefficient` | double | `0.0005` | Energy/tick per unit of `temperatureTolerance` — that gene's constant maintenance cost, charged even exactly at the optimum. |
| `fish.minCarnivoryToHunt` | double | `0.1` | Fish with `dietPosition` below this never attempt to hunt (SPEC.md §4.8). |
| `fish.huntRadius` | double | `40.0` | How far (world units) a fish scans for prey to attack. |
| `fish.maxHuntCandidatesPerAttempt` | int | `24` | Performance cap (SPEC.md §10, Milestone 10): at most this many candidates from a hunt's spatial-hash query are examined, even if more are in range — profiling found predation dominating per-tick cost at high population (see `docs/DECISIONS.md`). |
| `fish.baseDetectionChance` | double | `0.1` | Base per-tick chance of noticing a prey candidate, before contrast/preference/distance adjust it. |
| `fish.contrastDetectionWeight` | double | `1.2` | Detection chance added per unit of hue contrast (0..0.5) between prey and the local biome background (camouflage). |
| `fish.preferenceDetectionWeight` | double | `0.5` | Detection chance added when prey hue exactly matches the predator's `preyColorPreference` gene, tapering to 0 at maximum hue distance. |
| `fish.preySizePreferenceDetectionWeight` | double | `0.3` | Detection chance added when prey's relative mass exactly matches the predator's `preySizePreference` gene (SPEC.md §5.3, Milestone 17), tapering to 0 at maximum size mismatch. |
| `fish.baseCatchChance` | double | `0.5` | Base catch probability once a prey is detected and in range, before jaw/armor/spines/speed adjust it. |
| `fish.jawStrengthCatchWeight` | double | `0.6` | Catch-probability change per unit of the attacker's `jawStrength`. |
| `fish.armorCatchWeight` | double | `0.6` | Catch-probability change per unit of the prey's `armor` (subtracted). |
| `fish.spinesCatchWeight` | double | `0.4` | Catch-probability change per unit of the prey's `spines` (subtracted). |
| `fish.speedAdvantageCatchWeight` | double | `0.01` | Catch-probability change per unit of (attacker speed - prey speed), world units/sim-second. |
| `fish.jawStrengthUpkeepCoefficient` | double | `0.001` | Energy/tick upkeep per unit of `jawStrength`, whether or not this fish hunts that tick. |
| `fish.spinesUpkeepCoefficient` | double | `0.001` | Energy/tick upkeep per unit of `spines`. |
| `fish.toxicityUpkeepCoefficient` | double | `0.003` | Energy/tick upkeep per unit of `toxicity`. |
| `fish.armorMassPenaltyCoefficient` | double | `0.5` | Extra *effective* mass (movement-cost formula only, not actual body mass) added per unit of `armor`. |
| `fish.toxicityDamageCoefficient` | double | `8.0` | Energy damage to the attacker per unit of the eaten prey's `toxicity`, on a successful catch. |
| `fish.meatEnergyPerMass` | double | `3.0` | Energy value of one unit of prey body mass, on top of the prey's own stored energy, when eaten. |
| `fish.attackAttemptEnergyCost` | double | `0.05` | Energy cost charged the moment a predator commits to a lunge at a detected target (`aggression` gene, SPEC.md §5.3, Milestone 15) — win or lose. |
| `fish.failedAttackInjuryCost` | double | `0.3` | Additional energy cost when the prey escapes the catch roll (SPEC.md §5.3, Milestone 15: "injury risk"), on top of `attackAttemptEnergyCost`. |
| `fish.baseFatStorageCapacity` | double | `1000.0` | Baseline energy cap before the `fatStorageCapacity` gene's multiplier (SPEC.md §5.3, Milestone 16) — set far above anything a fish plausibly accumulates, so the cap is a no-op at the gene's default. |
| `fish.fatStorageCostCoefficient` | double | `0.1` | Energy/tick tax per unit `fatStorageCapacity` sits above its neutral default of `1.0`. Staying at or below the default costs nothing. |
| `fish.corpseReturnFraction` | double | `0.5` | Fraction of a dead fish's (stored energy + `meatEnergyPerMass * mass`), minus whatever a successful predator already ate, that returns to its current algae cell as detritus (SPEC.md §4.2/§4.8) instead of vanishing. Applies to every death. |
| `fish.cannibalismGeneticDistanceThreshold` | double | `0.08` | Genetic distance (SPEC.md §5.2) below which an attack counts as cannibalism — still a genetic-distance proxy, not the `speciesId` a fish carries as of Milestone 7 (see `docs/GENES.md`'s "Known simplifications"). |
| `fish.cannibalismEnergyMultiplier` | double | `0.5` | Multiplier applied to energy gained from a cannibalistic catch (SPEC.md §4.8: "can be allowed but penalized"). |
| `fish.mateSearchRadius` | double | `40.0` | How far (world units) a fish scans for a sexual-reproduction mate (SPEC.md §4.7). |
| `fish.matingCompatibilityDistanceThreshold` | double | `0.15` | Genetic distance (SPEC.md §5.2) beyond which two fish are not "compatible" enough to mate — "what makes species real rather than just visual clusters" (SPEC.md §4.7). |
| `fish.matingHueToleranceMax` | double | `0.5` | Widest acceptable `bodyHue` window a fish with `matePreferenceStrength` at its minimum will accept in a mate. |
| `fish.matingHueToleranceMin` | double | `0.05` | Narrowest acceptable `bodyHue` window a fish with `matePreferenceStrength` at its maximum will accept in a mate. Must be `<= matingHueToleranceMax`. |

## `genetics` (SPEC.md §4.7)

| Field | Type | Default | Meaning |
|---|---|---|---|
| `genetics.mutationRate` | double | `0.1` | Per-gene probability of mutating at all, on each reproduction event. |
| `genetics.rareMutationChance` | double | `0.01` | Of the genes that do mutate, the fraction that get a rare large-effect mutation instead. |
| `genetics.rareMutationScaleMultiplier` | double | `5.0` | Multiplier applied to a gene's `mutationScale` for a rare mutation (helps escape local optima). |

## `environment` (SPEC.md §4.9, Milestone 5)

Defaults to a single uniform biome and no map image, so `new SimConfig()` needs no filesystem
access — see `docs/DECISIONS.md`. `y` is depth: `0` is shallow/surface, increasing `y` is deeper.

| Field | Type | Default | Meaning |
|---|---|---|---|
| `environment.mapImage` | string or `null` | `null` | Path (repo-root-relative, like the main config file) to a PNG whose pixel colors are matched against each biome's `mapColor`. `null`/empty means "no map, use `biomes[0]` everywhere." The image's own pixel dimensions become the biome grid's resolution. |
| `environment.biomes` | list of biome | one default biome | See the sub-table below. |
| `environment.barriers` | list of barrier | `[]` | See the sub-table below. |
| `environment.lightAttenuationPerUnitDepth` | double | `0.0015` | Fraction of light lost per world unit of depth (exponential/Beer-Lambert-like: `light = biome.light * exp(-k*y)`). |
| `environment.temperatureDropPerUnitDepth` | double | `0.01` | Degrees lost per world unit of depth (linear). |

Each entry in `environment.biomes`:

| Field | Type | Default | Meaning |
|---|---|---|---|
| `id` | string | — (required) | Referenced by nothing else yet; useful for debugging/future UI. |
| `mapColor` | string | `"#000000"` | Hex color (`#RRGGBB`) matched (nearest) against `mapImage` pixels. |
| `temperature` | double | `15.0` | Baseline temperature before the depth gradient. Matches `optimalTemperature`'s gene default. |
| `light` | double | `1.0` | Baseline light before depth attenuation. |
| `foodGrowthMultiplier` | double | `1.0` | Multiplies the algae grid's `growthRate` for cells in this biome. |
| `currentX` / `currentY` | double | `0.0` | Steady push (world units/sim-second²) applied to fish in this biome, same as any other steering force. |
| `backgroundHue` | float | `0.55` | Hue `[0,1]` for rendering and future camouflage (Milestone 6). |

Each entry in `environment.barriers`:

| Field | Type | Default | Meaning |
|---|---|---|---|
| `id` | string | — (required) | Referenced at runtime by `BarrierSet.setActive(id, bool)` to script a vicariance event. |
| `minX`/`minY`/`maxX`/`maxY` | double | — (required) | The rectangle fish can't enter while `active`. A wall "with a gap" is just two barriers with space between them. |
| `active` | boolean | `true` | Whether the barrier currently blocks movement. |

## `species` (SPEC.md §6, Milestone 7)

| Field | Type | Default | Meaning |
|---|---|---|---|
| `species.reclusterIntervalTicks` | long | `200` | How often (ticks) the living population is re-clustered into species (`SpeciesTracker`). |
| `species.compatibilityThreshold` | double | `0.15` | Genetic distance (SPEC.md §5.2) within which a fish matches an existing species' representative genome, instead of founding a new one. |

## `brain` (SPEC.md §4.6 Stage 2, Milestone 9)

Defaults to `mode: STEERING` — the original gene-weighted steering behavior, completely
unaffected unless a config explicitly opts into `NEURAL` or `HYBRID`. See `docs/ARCHITECTURE.md`
for what each mode actually does and `configs/neural-brains.json` for a ready-to-run example.

| Field | Type | Default | Meaning |
|---|---|---|---|
| `brain.mode` | `STEERING`/`NEURAL`/`HYBRID` | `STEERING` | Which behavior source drives movement/attack/mate decisions (SPEC.md §4.6: "choosing steering, neural, or hybrid"). |
| `brain.hiddenLayerSize` | int | `12` | Hidden-layer width of the fixed-topology feedforward network. Fixed for the whole run — no NEAT-style topology evolution yet. |
| `brain.weightInitRange` | float | `1.0` | Founder brain weights are drawn uniformly from `[-weightInitRange, weightInitRange]`. |
| `brain.weightMutationRate` | double | `0.1` | Per-weight mutation probability on reproduction, same pattern as `genetics.mutationRate`. |
| `brain.weightMutationScale` | float | `0.3` | Std. dev. of the Gaussian noise added to a mutating weight. |
| `brain.rareMutationChance` | double | `0.01` | Of the weights that mutate, the fraction that get a rare large-effect mutation instead. |
| `brain.rareMutationScaleMultiplier` | float | `5.0` | Multiplier applied to `weightMutationScale` for a rare mutation. |
| `brain.weightClampRange` | float | `4.0` | Numerical hygiene, not a modeled constraint — keeps weights from drifting unboundedly over many generations. |
| `brain.senseRadius` | double | `80.0` | How far (world units) a brain-enabled fish senses food/threat/prey/mate/same-species-neighbor for its inputs. |
| `brain.maxTurnRadiansPerTick` | float | `0.3` | Radians the "turn" output can redirect a fish's heading in one tick, at full deflection. |
| `brain.attackGateThreshold` | float | `0.0` | The "attack/eat" output must exceed this for a brain-enabled, hunting-capable fish to attempt a hunt this tick. |
| `brain.mateGateThreshold` | float | `0.0` | The "mate readiness" output must exceed this for a brain-enabled fish to attempt sexual mate-seeking this tick. |
| `brain.schoolingCohesionWeight` | double | `40.0` | Steering weight for the brain's *additional* schooling-cohesion pull (on top of any the `schoolingCohesion` gene already adds — see `fish.schoolingCohesionWeight` below), scaled by the "schooling urge" output. `NEURAL`/`HYBRID` only. |
| `brain.oscillatorPeriodTicks` | long | `300` | Ticks per full cycle of the internal-oscillator input (SPEC.md §4.6: "an internal oscillator"). |

## `events` (SPEC.md §4.9, Milestone 10)

Environmental events. Everything defaults to disabled/empty, so a config that never mentions
`events` behaves exactly as before this existed. See `docs/ARCHITECTURE.md` for how seasons,
climate shift, and scripted events actually reach `Environment`/`AlgaeGrid`.

| Field | Type | Default | Meaning |
|---|---|---|---|
| `events.seasonsEnabled` | boolean | `false` | Cyclic modulation of temperature and food growth — a "year." |
| `events.seasonPeriodTicks` | long | `9000` | Ticks per full season cycle. |
| `events.seasonTemperatureAmplitude` | double | `5.0` | +/- degrees around each biome's own base temperature, at the seasonal cycle's peak. |
| `events.seasonGrowthAmplitude` | double | `0.3` | +/- fraction around 1.0x food growth, at the seasonal cycle's peak. |
| `events.climateShiftPerTick` | double | `0.0` | Degrees/tick, applied cumulatively for the whole run — gradual climate shift. `0` disables it. |
| `events.dayNightEnabled` | boolean | `false` | Cyclic day/night light modulation (SPEC.md §5.3, Milestone 21). Disabled by default, same as `seasonsEnabled`. |
| `events.dayNightPeriodTicks` | long | `900` | Ticks per full day/night cycle — much shorter than a season, since a "day" should repeat many times within one. |
| `events.dayNightLightAmplitude` | double | `0.5` | +/- fraction around 1.0x light, at the day/night cycle's peak (noon) and trough (midnight). |
| `events.scriptedEvents` | list of scripted event | `[]` | Food booms/crashes and disasters, each firing at its own `triggerTick`. See the sub-table below. |

Each entry in `events.scriptedEvents`:

| Field | Type | Default | Meaning |
|---|---|---|---|
| `id` | string | `""` | Referenced by nothing else; useful for debugging/event-log messages. |
| `type` | `FOOD_BOOM`/`FOOD_CRASH`/`DISASTER` | `FOOD_BOOM` | `FOOD_BOOM`/`FOOD_CRASH` multiply algae growth for a duration; `DISASTER` is instantaneous — it directly kills fish and/or clears algae within a region. |
| `triggerTick` | long | — (required) | The tick this event fires. |
| `durationTicks` | long | `0` | `FOOD_BOOM`/`FOOD_CRASH` only; must be positive for those types. Ignored for `DISASTER`. |
| `growthMultiplier` | double | `1.0` | `FOOD_BOOM`/`FOOD_CRASH` only: algae growth multiplier while active (e.g. `2.0` = a boom, `0.2` = a crash). |
| `minX`/`minY`/`maxX`/`maxY` | double | — (required for `DISASTER`) | The affected rectangle. |
| `killFish` | boolean | `true` | `DISASTER` only. |
| `clearAlgae` | boolean | `true` | `DISASTER` only. |

## Example

```json
{
  "tickRate": 30,
  "worldWidth": 1000.0,
  "worldHeight": 1000.0,
  "seed": 1,
  "maxTicksPerFrame": 10
}
```

`algae`, `fish`, `genetics`, and `environment` may be omitted entirely (as in the minimal example
above) to take every default listed in this file, or overridden partially — e.g.
`{"fish": {"initialCount": 500}}` keeps every other `fish.*` default. `configs/default.json`
overrides `environment` with a real four-biome map (`configs/maps/default.png`) and an example
(inactive) barrier; see that file for a complete, realistic `environment` block.
`configs/seed-predators.json` (SPEC.md §4.8) is the same map plus `fish.founderGeneOverrides`
set for carnivore-leaning founders, so predation shows up immediately instead of waiting for
mutation to discover it.

More fields will be added here as milestones introduce them (senses, speciation, ...) — SPEC.md
§3.4 requires every tunable to be documented.
