package com.fishsim.core;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.fishsim.sim.config.SimConfig;

/**
 * Draws the (currently empty) world: bounds and a reference grid. Fish, food, biomes etc. get
 * their own renderers in later milestones (SPEC.md §7.1) — this class stays focused on the
 * environment.
 */
final class WorldRenderer {

    private static final float GRID_SPACING = 50f;
    private static final Color GRID_COLOR = new Color(0.25f, 0.32f, 0.38f, 1f);
    private static final Color BOUNDS_COLOR = Color.WHITE;

    private final ShapeRenderer shapes = new ShapeRenderer();

    void render(OrthographicCamera camera, SimConfig config) {
        float width = (float) config.worldWidth;
        float height = (float) config.worldHeight;

        shapes.setProjectionMatrix(camera.combined);

        shapes.begin(ShapeRenderer.ShapeType.Line);
        shapes.setColor(GRID_COLOR);
        for (float x = 0; x <= width; x += GRID_SPACING) {
            shapes.line(x, 0, x, height);
        }
        for (float y = 0; y <= height; y += GRID_SPACING) {
            shapes.line(0, y, width, y);
        }
        shapes.setColor(BOUNDS_COLOR);
        shapes.rect(0, 0, width, height);
        shapes.end();
    }

    void dispose() {
        shapes.dispose();
    }
}
