package com.fishsim.sim.species;

import com.fishsim.sim.config.SpeciesConfig;
import com.fishsim.sim.fish.FishPopulation;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.genetics.GeneticDistance;
import com.fishsim.sim.genetics.Genome;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Threshold-based clustering against species representatives, similar to NEAT speciation
 * (SPEC.md §6). Every {@code species.reclusterIntervalTicks}, every living fish is matched to
 * the closest existing species within {@code species.compatibilityThreshold} of its genome; a
 * fish matching none founds a new species — including species founded earlier in the *same*
 * pass, so the very first reclustering (with no pre-existing species at all) still clusters
 * properly instead of every fish founding its own singleton species. A species' representative
 * genome is a running centroid of its current members (recomputed each pass, seeded by the
 * founder's own genome until it has more members), not a fixed founder snapshot, so a species
 * can keep tracking its population as it drifts rather than "aging out" the moment everyone
 * moves together.
 *
 * A new species' parent is recorded from the founding fish's own {@code birthSpeciesId} (SPEC.md
 * §4.7: "every fish records ... species ID at birth") — the species its parent(s) actually
 * belonged to, not a distance-based guess at reclustering time.
 */
public final class SpeciesTracker {

    private final List<Species> allSpecies = new ArrayList<>();
    private final List<SpeciesEvent> events = new ArrayList<>();
    private boolean hasReclustered = false;

    public void maybeRecluster(long tick, FishPopulation fish, SpeciesConfig config) {
        if (hasReclustered && tick % config.reclusterIntervalTicks != 0) {
            return;
        }
        hasReclustered = true;
        recluster(tick, fish, config);
    }

    /** Whether the very first clustering pass has happened yet — save/load (SPEC.md §9) needs this to reproduce {@link #maybeRecluster}'s exact future timing after a restore. */
    public boolean hasReclustered() {
        return hasReclustered;
    }

    private void recluster(long tick, FishPopulation fish, SpeciesConfig config) {
        int geneCount = GeneRegistry.STANDARD.size();
        List<double[]> genomeSum = new ArrayList<>(allSpecies.size());
        List<Integer> memberCount = new ArrayList<>(allSpecies.size());
        for (int s = 0; s < allSpecies.size(); s++) {
            genomeSum.add(new double[geneCount]);
            memberCount.add(0);
        }

        for (int i = 0; i < fish.count(); i++) {
            Genome genome = fish.genome(i);
            int assigned = findMatchingSpecies(genome, config);
            if (assigned < 0) {
                // Founds a species available to match against for the rest of *this* pass too,
                // not just future passes — otherwise the first-ever pass (no species exist yet)
                // would turn every fish into its own singleton species.
                assigned = foundNewSpecies(tick, fish.birthSpeciesId(i), genome);
                genomeSum.add(new double[geneCount]);
                memberCount.add(0);
            }
            fish.setSpeciesId(i, assigned);
            double[] sum = genomeSum.get(assigned);
            for (int g = 0; g < geneCount; g++) {
                sum[g] += genome.get(g);
            }
            memberCount.set(assigned, memberCount.get(assigned) + 1);
        }

        for (int s = 0; s < allSpecies.size(); s++) {
            Species species = allSpecies.get(s);
            int count = memberCount.get(s);
            species.currentPopulation = count;
            if (count > 0) {
                double[] sum = genomeSum.get(s);
                float[] representative = new float[geneCount];
                for (int g = 0; g < geneCount; g++) {
                    representative[g] = (float) (sum[g] / count);
                }
                species.representativeGenome = representative;
                species.peakPopulation = Math.max(species.peakPopulation, count);
            } else if (!species.isExtinct()) {
                species.extinctionTick = tick;
                events.add(new SpeciesEvent(tick,
                    "Species " + species.name + " (#" + species.id + ") went extinct"));
            }
        }
    }

    private int findMatchingSpecies(Genome genome, SpeciesConfig config) {
        int best = -1;
        double bestDistance = Double.MAX_VALUE;
        for (int s = 0; s < allSpecies.size(); s++) {
            double distance = GeneticDistance.distance(
                genome, new Genome(allSpecies.get(s).representativeGenome()), GeneRegistry.STANDARD);
            if (distance <= config.compatibilityThreshold && distance < bestDistance) {
                bestDistance = distance;
                best = s;
            }
        }
        return best;
    }

    private int foundNewSpecies(long tick, int parentSpeciesId, Genome genome) {
        int id = allSpecies.size();
        float[] representative = new float[genome.size()];
        for (int g = 0; g < representative.length; g++) {
            representative[g] = genome.get(g);
        }
        String name = SpeciesNamer.generate(id);
        // Golden-ratio-conjugate stepping: well-distributed, visually distinct hues in sequence
        // without needing the RNG (species creation shouldn't perturb the sim's random stream).
        float colorHue = (float) ((id * 0.6180339887498949) % 1.0);
        Species species = new Species(id, parentSpeciesId, tick, name, colorHue, representative);
        allSpecies.add(species);
        String parentNote = parentSpeciesId == Species.NO_PARENT ? "" : " from #" + parentSpeciesId;
        events.add(new SpeciesEvent(tick, "New species " + name + " (#" + id + ") arose" + parentNote));
        return id;
    }

    /** Every species ever recorded, alive or extinct, in creation order (index == id). */
    public List<Species> allSpecies() {
        return Collections.unmodifiableList(allSpecies);
    }

    public List<Species> livingSpecies() {
        List<Species> living = new ArrayList<>();
        for (Species species : allSpecies) {
            if (!species.isExtinct()) {
                living.add(species);
            }
        }
        return living;
    }

    /** Same count as {@code livingSpecies().size()} without allocating a list — safe to call every tick. */
    public int livingSpeciesCount() {
        int count = 0;
        for (Species species : allSpecies) {
            if (!species.isExtinct()) {
                count++;
            }
        }
        return count;
    }

    public List<SpeciesEvent> events() {
        return Collections.unmodifiableList(events);
    }

    /**
     * Replaces all tracked state with previously captured values (SPEC.md §9 save/load —
     * "species history" is explicitly part of "full world state"). The caller is responsible for
     * producing valid {@link Species}/{@link SpeciesEvent} instances; a save/load implementation
     * outside this package can do that via Gson deserializing them directly (both are plain data
     * with no invariants beyond their fields, so bypassing their package-private constructors via
     * reflection — Gson's standard behavior for a type with no accessible no-arg constructor — is
     * safe here), without this package needing to expose a public reconstruction API of its own.
     */
    public void restoreFrom(List<Species> species, List<SpeciesEvent> restoredEvents, boolean hasReclusteredBefore) {
        allSpecies.clear();
        allSpecies.addAll(species);
        events.clear();
        events.addAll(restoredEvents);
        hasReclustered = hasReclusteredBefore;
    }
}
