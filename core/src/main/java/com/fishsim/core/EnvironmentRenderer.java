package com.fishsim.core;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.fishsim.sim.environment.Barrier;
import com.fishsim.sim.environment.BiomeMap;
import com.fishsim.sim.environment.Environment;

/**
 * Draws the biome background (each biome's hue, muted and dark so fish/algae read clearly on
 * top — SPEC.md §7.2's natural-colors overlay, early) and active barriers as solid rock. Drawn
 * first, underneath everything else; {@link AlgaeRenderer} is alpha-blended so this shows
 * through barren cells.
 */
final class EnvironmentRenderer {

    private static final Color BARRIER_COLOR = new Color(0.22f, 0.2f, 0.18f, 1f);

    private final ShapeRenderer shapes = new ShapeRenderer();
    private final Color scratch = new Color();

    void render(OrthographicCamera camera, Environment environment, double worldWidth, double worldHeight) {
        BiomeMap map = environment.biomeMap();
        float cellWidth = (float) (worldWidth / map.gridWidth());
        float cellHeight = (float) (worldHeight / map.gridHeight());

        shapes.setProjectionMatrix(camera.combined);
        shapes.begin(ShapeRenderer.ShapeType.Filled);

        for (int cy = 0; cy < map.gridHeight(); cy++) {
            double worldY = (cy + 0.5) * cellHeight;
            for (int cx = 0; cx < map.gridWidth(); cx++) {
                double worldX = (cx + 0.5) * cellWidth;
                float hue = environment.biomeAt(worldX, worldY).backgroundHue;
                HsvColor.toRgb(hue * 360f, 0.5f, 0.3f, scratch);
                shapes.setColor(scratch);
                shapes.rect(cx * cellWidth, cy * cellHeight, cellWidth, cellHeight);
            }
        }

        shapes.setColor(BARRIER_COLOR);
        for (Barrier barrier : environment.barriers().barriers()) {
            if (!barrier.isActive()) {
                continue;
            }
            shapes.rect((float) barrier.minX, (float) barrier.minY,
                (float) (barrier.maxX - barrier.minX), (float) (barrier.maxY - barrier.minY));
        }

        shapes.end();
    }

    void dispose() {
        shapes.dispose();
    }
}
