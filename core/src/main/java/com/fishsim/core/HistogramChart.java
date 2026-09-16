package com.fishsim.core;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.fishsim.sim.fish.FishPopulation;
import com.fishsim.sim.genetics.GeneDef;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.world.World;

/**
 * Distribution of the currently-selected gene across the current population (SPEC.md §7.3: "shows
 * bimodal splits during divergence") — computed fresh from {@code world.getFish()} every frame
 * rather than cached, since it's a live snapshot, not a time series (that's {@link
 * TraitGraphChart}'s job).
 */
final class HistogramChart extends ChartWidget {

    private static final int BIN_COUNT = 24;

    private final World world;
    private final ViewState viewState;
    private final BitmapFont font;
    private final Color barColor = new Color(0.4f, 0.75f, 1f, 0.9f);

    HistogramChart(World world, ViewState viewState, BitmapFont font) {
        this.world = world;
        this.viewState = viewState;
        this.font = font;
    }

    @Override
    protected void drawContent(ShapeRenderer shapes, float x, float y, float width, float height) {
        GeneDef gene = GeneRegistry.STANDARD.get(viewState.selectedGeneIndex);
        FishPopulation fish = world.getFish();
        int[] bins = new int[BIN_COUNT];
        int maxBin = 1;
        for (int i = 0; i < fish.count(); i++) {
            float value = fish.genome(i).get(viewState.selectedGeneIndex);
            int bin = (int) ((value - gene.min) / gene.range() * BIN_COUNT);
            bin = Math.max(0, Math.min(BIN_COUNT - 1, bin));
            bins[bin]++;
            maxBin = Math.max(maxBin, bins[bin]);
        }

        shapes.begin(ShapeRenderer.ShapeType.Filled);
        shapes.setColor(barColor);
        float binWidth = width / BIN_COUNT;
        for (int b = 0; b < BIN_COUNT; b++) {
            float barHeight = (bins[b] / (float) maxBin) * height;
            shapes.rect(x + b * binWidth, y, binWidth * 0.9f, barHeight);
        }
        shapes.end();
    }

    @Override
    protected void drawLabels(Batch batch, float x, float y, float width, float height) {
        GeneDef gene = GeneRegistry.STANDARD.get(viewState.selectedGeneIndex);
        font.setColor(Color.WHITE);
        font.draw(batch, gene.displayName + " distribution — current population, " + world.getFish().count() + " fish",
            x + 2, y + height - 2);
    }
}
