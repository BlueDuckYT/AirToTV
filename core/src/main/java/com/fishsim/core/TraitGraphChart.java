package com.fishsim.core;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.fishsim.sim.fish.FishPopulation;
import com.fishsim.sim.genetics.GeneDef;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.species.Species;
import com.fishsim.sim.species.SpeciesTracker;
import com.fishsim.sim.stats.HistorySample;
import com.fishsim.sim.world.World;

import java.util.List;

/**
 * The currently-selected gene's population mean over time (SPEC.md §7.3: "average and spread of
 * any selected gene over time, optionally per species"). Only the mean is plotted — SPEC.md's
 * "spread" (e.g. standard deviation) isn't recorded per-sample by {@link
 * com.fishsim.sim.stats.PopulationHistory} yet (it only tracks the mean), so a spread band isn't
 * drawn here; a real one is a natural follow-up once that's tracked (see docs/DECISIONS.md).
 *
 * "Optionally per species" ({@link ViewState#traitPerSpeciesSnapshot}) swaps the time-series line
 * for a live snapshot instead: one bar per currently-living species, computed on the spot from
 * {@code world.getFish()} — {@link com.fishsim.sim.stats.PopulationHistory} only records the
 * *global* gene mean per sample (recording it per-species too, every sample, for every gene, would
 * multiply memory by species count for a feature that's mostly useful as a current-moment
 * comparison), so the per-species view trades history for being always up to date instead.
 */
final class TraitGraphChart extends ChartWidget {

    private final World world;
    private final ViewState viewState;
    private final BitmapFont font;

    TraitGraphChart(World world, ViewState viewState, BitmapFont font) {
        this.world = world;
        this.viewState = viewState;
        this.font = font;
    }

    @Override
    protected void drawContent(ShapeRenderer shapes, float x, float y, float width, float height) {
        GeneDef gene = GeneRegistry.STANDARD.get(viewState.selectedGeneIndex);
        if (viewState.traitPerSpeciesSnapshot) {
            drawPerSpeciesSnapshot(shapes, gene, x, y, width, height);
        } else {
            drawHistoryLine(shapes, gene, x, y, width, height);
        }
    }

    private void drawHistoryLine(ShapeRenderer shapes, GeneDef gene, float x, float y, float width, float height) {
        List<HistorySample> samples = world.getHistory().samples();
        if (samples.isEmpty()) {
            return;
        }
        float stepX = samples.size() > 1 ? width / (samples.size() - 1) : width;

        shapes.begin(ShapeRenderer.ShapeType.Line);
        shapes.setColor(Color.WHITE);
        float prevX = x;
        float prevY = y + normalize(samples.get(0).geneMeans[viewState.selectedGeneIndex], gene) * height;
        for (int i = 1; i < samples.size(); i++) {
            float py = y + normalize(samples.get(i).geneMeans[viewState.selectedGeneIndex], gene) * height;
            float px = x + i * stepX;
            shapes.line(prevX, prevY, px, py);
            prevX = px;
            prevY = py;
        }
        shapes.end();
    }

    private void drawPerSpeciesSnapshot(ShapeRenderer shapes, GeneDef gene, float x, float y, float width, float height) {
        List<Species> living = world.getSpeciesTracker().livingSpecies();
        if (living.isEmpty()) {
            return;
        }
        FishPopulation fish = world.getFish();
        double[] sums = new double[living.size()];
        int[] counts = new int[living.size()];
        for (int i = 0; i < fish.count(); i++) {
            int speciesId = fish.speciesId(i);
            for (int s = 0; s < living.size(); s++) {
                if (living.get(s).id == speciesId) {
                    sums[s] += fish.genome(i).get(viewState.selectedGeneIndex);
                    counts[s]++;
                    break;
                }
            }
        }

        shapes.begin(ShapeRenderer.ShapeType.Filled);
        float barWidth = width / living.size();
        for (int s = 0; s < living.size(); s++) {
            if (counts[s] == 0) {
                continue;
            }
            float mean = (float) (sums[s] / counts[s]);
            float barHeight = normalize(mean, gene) * height;
            HsvColor.toRgb(living.get(s).colorHue * 360f, 0.6f, 0.8f, scratch);
            shapes.setColor(scratch);
            shapes.rect(x + s * barWidth, y, barWidth * 0.85f, barHeight);
        }
        shapes.end();
    }

    private final Color scratch = new Color();

    private static float normalize(float value, GeneDef gene) {
        return (value - gene.min) / gene.range();
    }

    @Override
    protected void drawLabels(Batch batch, float x, float y, float width, float height) {
        GeneDef gene = GeneRegistry.STANDARD.get(viewState.selectedGeneIndex);
        font.setColor(Color.WHITE);
        String mode = viewState.traitPerSpeciesSnapshot ? "per-species snapshot" : "population mean over time";
        font.draw(batch, gene.displayName + " (" + mode + ") range [" + gene.min + ", " + gene.max + "]",
            x + 2, y + height - 2);
    }
}
