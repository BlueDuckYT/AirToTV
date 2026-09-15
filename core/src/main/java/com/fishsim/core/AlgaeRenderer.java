package com.fishsim.core;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.fishsim.sim.ecology.AlgaeGrid;

/**
 * Draws each algae cell tinted by how much food energy it holds (SPEC.md §7.3 food density
 * overlay, early). Alpha-blended (barren = fully transparent, lush = mostly opaque green) so the
 * biome background ({@link EnvironmentRenderer}, drawn first) still shows through underneath.
 */
final class AlgaeRenderer {

    private static final Color BARREN = new Color(0.13f, 0.5f, 0.22f, 0f);
    private static final Color LUSH = new Color(0.13f, 0.5f, 0.22f, 0.85f);

    private final ShapeRenderer shapes = new ShapeRenderer();
    private final Color scratch = new Color();

    void render(OrthographicCamera camera, AlgaeGrid algae, double maxEnergyPerCell) {
        float cellSize = (float) algae.cellSize();

        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        shapes.setProjectionMatrix(camera.combined);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        for (int cy = 0; cy < algae.gridHeight(); cy++) {
            for (int cx = 0; cx < algae.gridWidth(); cx++) {
                double fraction = maxEnergyPerCell > 0 ? algae.energyAt(cx, cy) / maxEnergyPerCell : 0;
                scratch.set(BARREN).lerp(LUSH, (float) clamp01(fraction));
                shapes.setColor(scratch);
                shapes.rect(cx * cellSize, cy * cellSize, cellSize, cellSize);
            }
        }
        shapes.end();
        Gdx.gl.glDisable(GL20.GL_BLEND);
    }

    private static double clamp01(double v) {
        return Math.max(0, Math.min(1, v));
    }

    void dispose() {
        shapes.dispose();
    }
}
