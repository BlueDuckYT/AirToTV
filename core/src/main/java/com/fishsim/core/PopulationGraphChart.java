package com.fishsim.core;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.fishsim.sim.species.Species;
import com.fishsim.sim.species.SpeciesTracker;
import com.fishsim.sim.stats.HistorySample;
import com.fishsim.sim.world.World;

import java.util.List;

/**
 * Population per species over time as a stacked area, plus total fish/food/system energy as
 * independently-normalized trend lines (SPEC.md §7.3). Each sample already records exactly which
 * species were alive and how many of each ({@link HistorySample}), stacked in ascending species-id
 * order so a given species' band stays in a consistent position relative to its neighbors across
 * frames; its fixed, id-derived {@code colorHue} (see {@code SpeciesTracker}) keeps its color
 * consistent too, so a band is recognizable across the whole timeline even as other species
 * appear/disappear around it.
 *
 * Simplification: only species alive *at each individual sample* are stacked — a species that has
 * gone fully extinct contributes nothing to later samples (correctly) but also isn't rendered as
 * a "closed" band tapering to zero the way a true continuous-history stacked area would; the total
 * fish-count line on top makes it visible whenever the stacked bands' combined height doesn't
 * cover the whole population (i.e., most of it is happening in a species that already existed
 * across the visible window — since it disappears from *only* the samples after it died, not
 * before, the shape still reads as roughly correct, just not perfectly smooth at extinction edges).
 */
final class PopulationGraphChart extends ChartWidget {

    private final World world;
    private final BitmapFont font;
    private final Color scratch = new Color();

    PopulationGraphChart(World world, BitmapFont font) {
        this.world = world;
        this.font = font;
    }

    @Override
    protected void drawContent(ShapeRenderer shapes, float x, float y, float width, float height) {
        List<HistorySample> samples = world.getHistory().samples();
        if (samples.isEmpty()) {
            return;
        }
        SpeciesTracker tracker = world.getSpeciesTracker();

        int maxStack = 1;
        int maxFish = 1;
        double maxAlgae = 1;
        double maxSystem = 1;
        for (HistorySample s : samples) {
            int sum = 0;
            for (int p : s.speciesPopulations) {
                sum += p;
            }
            maxStack = Math.max(maxStack, sum);
            maxFish = Math.max(maxFish, s.fishCount);
            maxAlgae = Math.max(maxAlgae, s.algaeEnergy);
            maxSystem = Math.max(maxSystem, s.systemEnergy);
        }

        shapes.begin(ShapeRenderer.ShapeType.Filled);
        float stepX = samples.size() > 1 ? width / (samples.size() - 1) : width;
        float barWidth = Math.max(1f, stepX + 1);
        for (int i = 0; i < samples.size(); i++) {
            HistorySample s = samples.get(i);
            float px = x + i * stepX;
            float stackY = y;
            for (int idx : ascendingBySpeciesId(s.speciesIds)) {
                int pop = s.speciesPopulations[idx];
                if (pop <= 0) {
                    continue;
                }
                float bandHeight = (pop / (float) maxStack) * height;
                colorForSpecies(tracker, s.speciesIds[idx], scratch);
                shapes.setColor(scratch);
                shapes.rect(px, stackY, barWidth, bandHeight);
                stackY += bandHeight;
            }
        }
        shapes.end();

        shapes.begin(ShapeRenderer.ShapeType.Line);
        final int maxFishFinal = maxFish;
        final double maxAlgaeFinal = maxAlgae;
        final double maxSystemFinal = maxSystem;
        drawTrendLine(shapes, samples, x, y, width, height, Color.WHITE, s -> s.fishCount / (float) maxFishFinal);
        drawTrendLine(shapes, samples, x, y, width, height, Color.GREEN, s -> (float) (s.algaeEnergy / maxAlgaeFinal));
        drawTrendLine(shapes, samples, x, y, width, height, Color.CYAN, s -> (float) (s.systemEnergy / maxSystemFinal));
        shapes.end();
    }

    @Override
    protected void drawLabels(Batch batch, float x, float y, float width, float height) {
        font.setColor(Color.WHITE);
        font.draw(batch, "Population by species (stacked); white=fish, green=food, cyan=system energy", x + 2, y + height - 2);
    }

    private interface SeriesFn {
        float value(HistorySample sample);
    }

    private void drawTrendLine(ShapeRenderer shapes, List<HistorySample> samples, float x, float y, float width,
                                float height, Color color, SeriesFn fn) {
        shapes.setColor(color);
        float stepX = samples.size() > 1 ? width / (samples.size() - 1) : width;
        float prevX = x;
        float prevY = y + fn.value(samples.get(0)) * height;
        for (int i = 1; i < samples.size(); i++) {
            float px = x + i * stepX;
            float py = y + fn.value(samples.get(i)) * height;
            shapes.line(prevX, prevY, px, py);
            prevX = px;
            prevY = py;
        }
    }

    private static void colorForSpecies(SpeciesTracker tracker, int speciesId, Color out) {
        for (Species species : tracker.allSpecies()) {
            if (species.id == speciesId) {
                HsvColor.toRgb(species.colorHue * 360f, 0.6f, 0.75f, out);
                return;
            }
        }
        out.set(Color.GRAY);
    }

    /** Simple insertion sort — species-per-sample counts are small (tens at most), not worth a Comparator/boxing allocation every frame. */
    private static int[] ascendingBySpeciesId(int[] speciesIds) {
        int[] order = new int[speciesIds.length];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        for (int i = 1; i < order.length; i++) {
            int key = order[i];
            int keyId = speciesIds[key];
            int j = i - 1;
            while (j >= 0 && speciesIds[order[j]] > keyId) {
                order[j + 1] = order[j];
                j--;
            }
            order[j + 1] = key;
        }
        return order;
    }
}
