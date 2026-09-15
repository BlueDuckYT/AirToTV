# Genes

Milestone 3 (Genetics) introduces the gene registry and a starting set of six genes. All are
registered in `com.fishsim.sim.genetics.GeneRegistry.STANDARD`
(`sim/src/main/java/com/fishsim/sim/genetics/GeneRegistry.java`), in the order below — that
registration order is a gene's index into every `Genome`'s value array (SPEC.md §5.1).

Genomes are haploid; reproduction is asexual-only so far (clone + mutation, SPEC.md §4.7).
Sexual reproduction and full tradeoff wiring (see "Known simplifications" below) arrive in later
milestones.

| Gene | Category | Range | Default | Effect | Cost / tradeoff |
|---|---|---|---|---|---|
| `bodyLength` | morphology | `[0.4, 2.5]` | `1.0` | Doubles as body mass, which drives basal metabolism (`mass^0.75`) and movement cost (`speed² × mass`) — SPEC.md §4.3. Also scales draw size in `core`'s `FishRenderer`. | Bigger fish cost more energy at rest and per unit of speed. |
| `bodyHue` | morphology | `[0, 1]` | `0.55` | Hue fraction used for procedural rendering color (SPEC.md §7.1) — fish with different genomes look different at a glance. | Purely cosmetic for now. Camouflage/signaling costs arrive with biomes (Milestone 5) and predation (Milestone 6). |
| `metabolismRate` | physiology | `[0.003, 0.03]` | `0.01` | Basal metabolism per tick = `metabolismRate × mass^0.75` (Kleiber's law, SPEC.md §4.1). | Directly costs energy every tick. |
| `clutchSize` | reproduction | `[1, 6]` | `2` | Offspring produced per reproduction event (rounded to nearest integer). | More offspring means less energy invested in each one — the parent pays `clutchSize × eggEnergy` total. |
| `eggEnergy` | reproduction | `[1, 10]` | `4` | Energy given to each offspring at birth, paid by the parent. | Higher means stronger offspring but fewer fit in one reproduction event's energy budget. |
| `reproductionEnergyThreshold` | reproduction | `[5, 50]` | `15` | Minimum energy a fish must have stored before it reproduces. | Low means breeding often but risking the parent's own survival; high means waiting for a surplus that may never come. |

## Known simplifications (to revisit in later milestones)

- **`metabolismRate` has a cost but no modeled upside.** SPEC.md §5.3's physiology table describes
  faster metabolism as "faster energy use, faster growth and movement" — the downside is wired up,
  the upside isn't yet, so selection has no reason not to just drive this gene toward its minimum.
  Milestone 4 ("Tradeoffs... verify selection actually changes gene averages over time") is where
  the full energy/cost model gets tied to genes properly; this gene is exactly the case that
  milestone needs to fix.
- **No maturity age.** A fish can reproduce as soon as it has enough energy, regardless of age.
  SPEC.md §5.3 lists a maturity age/size gene as a starting-point idea; not added yet to keep
  Milestone 3's scope to "a few genes."
- **`bodyLength` maps to mass linearly**, not through a more realistic volume-like scaling
  (e.g. `length³`). Simple on purpose — see `docs/DECISIONS.md`.

See `SPEC.md` §5.3 for the full long-term gene list this will keep drawing from.
