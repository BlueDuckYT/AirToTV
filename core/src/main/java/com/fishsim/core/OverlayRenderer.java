package com.fishsim.core;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.fishsim.sim.config.FishConfig;
import com.fishsim.sim.environment.Environment;
import com.fishsim.sim.fish.FishPopulation;
import com.fishsim.sim.genetics.GeneRegistry;

/**
 * Debug/analysis overlays toggled independently of the main render (SPEC.md §7.2): a temperature
 * heat map, the fish-fish spatial hash's cell grid, and "vision cones" (hunting and mate-search
 * radius) for the currently selected fish. Food density already has its own always-available
 * renderer ({@link AlgaeRenderer}); this class only covers the overlays that don't already have a
 * home elsewhere.
 *
 * Vision cones are drawn only for the selected fish, not the whole population — SPEC.md §7.2 just
 * says "vision cones" without specifying scope, and drawing a circle per hunting-capable fish at
 * real population sizes would be unreadable clutter rather than a useful debug aid; selecting a
 * fish to inspect its own ranges is the more legible reading of the requirement.
 */
final class OverlayRenderer {

    private static final Color COLD = new Color(0.15f, 0.35f, 0.9f, 0.55f);
    private static final Color HOT = new Color(0.95f, 0.25f, 0.1f, 0.55f);
    private static final Color GRID_COLOR = new Color(1f, 1f, 1f, 0.15f);
    private static final Color HUNT_RADIUS_COLOR = new Color(1f, 0.3f, 0.2f, 0.8f);
    private static final Color MATE_RADIUS_COLOR = new Color(1f, 0.5f, 0.85f, 0.8f);
    private static final double TEMPERATURE_MIN = 0.0;
    private static final double TEMPERATURE_MAX = 30.0;
    private static final int TEMPERATURE_GRID_CELLS = 40;

    private final ShapeRenderer shapes = new ShapeRenderer();
    private final Color scratch = new Color();

    void renderTemperature(OrthographicCamera camera, Environment environment, double worldWidth, double worldHeight) {
        float cellW = (float) (worldWidth / TEMPERATURE_GRID_CELLS);
        float cellH = (float) (worldHeight / TEMPERATURE_GRID_CELLS);

        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        shapes.setProjectionMatrix(camera.combined);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        for (int cy = 0; cy < TEMPERATURE_GRID_CELLS; cy++) {
            double worldY = (cy + 0.5) * cellH;
            for (int cx = 0; cx < TEMPERATURE_GRID_CELLS; cx++) {
                double worldX = (cx + 0.5) * cellW;
                double temperature = environment.temperatureAt(worldX, worldY);
                float fraction = (float) clamp01((temperature - TEMPERATURE_MIN) / (TEMPERATURE_MAX - TEMPERATURE_MIN));
                scratch.set(COLD).lerp(HOT, fraction);
                shapes.setColor(scratch);
                shapes.rect(cx * cellW, cy * cellH, cellW, cellH);
            }
        }
        shapes.end();
        Gdx.gl.glDisable(GL20.GL_BLEND);
    }

    void renderSpatialGrid(OrthographicCamera camera, double worldWidth, double worldHeight, double cellSize) {
        shapes.setProjectionMatrix(camera.combined);
        shapes.begin(ShapeRenderer.ShapeType.Line);
        shapes.setColor(GRID_COLOR);
        for (double x = 0; x <= worldWidth; x += cellSize) {
            shapes.line((float) x, 0, (float) x, (float) worldHeight);
        }
        for (double y = 0; y <= worldHeight; y += cellSize) {
            shapes.line(0, (float) y, (float) worldWidth, (float) y);
        }
        shapes.end();
    }

    void renderVisionCones(OrthographicCamera camera, FishPopulation fish, FishConfig config, ViewState viewState) {
        if (!viewState.hasSelection()) {
            return;
        }
        for (int i = 0; i < fish.count(); i++) {
            if (fish.fishId(i) != viewState.selectedFishId) {
                continue;
            }
            float x = (float) fish.x(i);
            float y = (float) fish.y(i);
            shapes.setProjectionMatrix(camera.combined);
            shapes.begin(ShapeRenderer.ShapeType.Line);
            float diet = fish.genome(i).get(GeneRegistry.DIET_POSITION_INDEX);
            if (diet >= config.minCarnivoryToHunt) {
                shapes.setColor(HUNT_RADIUS_COLOR);
                shapes.circle(x, y, (float) config.huntRadius, 32);
            }
            shapes.setColor(MATE_RADIUS_COLOR);
            shapes.circle(x, y, (float) config.mateSearchRadius, 32);
            shapes.end();
            return;
        }
    }

    private static double clamp01(double v) {
        return Math.max(0, Math.min(1, v));
    }

    void dispose() {
        shapes.dispose();
    }
}
