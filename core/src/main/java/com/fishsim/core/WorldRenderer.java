package com.fishsim.core;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.fishsim.sim.config.SimConfig;

/**
 * Draws the world boundary. Biomes/barriers get their own renderer once they exist
 * (SPEC.md §7.1, Milestone 5) — this class stays focused on the outer edge; the algae grid
 * (drawn underneath by {@link AlgaeRenderer}) already shows structure inside it, so a separate
 * reference grid on top would just be clutter.
 */
final class WorldRenderer {

    private static final Color BOUNDS_COLOR = Color.WHITE;

    private final ShapeRenderer shapes = new ShapeRenderer();

    void render(OrthographicCamera camera, SimConfig config) {
        float width = (float) config.worldWidth;
        float height = (float) config.worldHeight;

        shapes.setProjectionMatrix(camera.combined);
        shapes.begin(ShapeRenderer.ShapeType.Line);
        shapes.setColor(BOUNDS_COLOR);
        shapes.rect(0, 0, width, height);
        shapes.end();
    }

    void dispose() {
        shapes.dispose();
    }
}
