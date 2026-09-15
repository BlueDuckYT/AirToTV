package com.fishsim.core;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.fishsim.sim.fish.FishPopulation;

/**
 * Draws each fish as a small triangle pointing along its velocity, tinted by energy (red =
 * starving, blue = thriving). Placeholder until Milestone 3+ draws fish procedurally from genes
 * (SPEC.md §7.1) — this just needs to make wandering/eating/dying visible for now.
 */
final class FishRenderer {

    private static final Color STARVING = Color.RED;
    private static final Color THRIVING = new Color(0.55f, 0.8f, 1f, 1f);
    private static final float BODY_LENGTH = 8f;
    private static final float BODY_WIDTH = 4f;

    private final ShapeRenderer shapes = new ShapeRenderer();
    private final Color scratch = new Color();

    void render(OrthographicCamera camera, FishPopulation fish, double referenceEnergy) {
        shapes.setProjectionMatrix(camera.combined);
        shapes.begin(ShapeRenderer.ShapeType.Filled);
        for (int i = 0; i < fish.count(); i++) {
            drawFish(fish, i, referenceEnergy);
        }
        shapes.end();
    }

    private void drawFish(FishPopulation fish, int i, double referenceEnergy) {
        double x = fish.x(i);
        double y = fish.y(i);
        double vx = fish.vx(i);
        double vy = fish.vy(i);
        double speed = Math.hypot(vx, vy);
        double headX = speed > 1e-6 ? vx / speed : 1;
        double headY = speed > 1e-6 ? vy / speed : 0;
        double sideX = -headY;
        double sideY = headX;

        float noseX = (float) (x + headX * BODY_LENGTH * 0.6);
        float noseY = (float) (y + headY * BODY_LENGTH * 0.6);
        float tailLeftX = (float) (x - headX * BODY_LENGTH * 0.4 + sideX * BODY_WIDTH * 0.5);
        float tailLeftY = (float) (y - headY * BODY_LENGTH * 0.4 + sideY * BODY_WIDTH * 0.5);
        float tailRightX = (float) (x - headX * BODY_LENGTH * 0.4 - sideX * BODY_WIDTH * 0.5);
        float tailRightY = (float) (y - headY * BODY_LENGTH * 0.4 - sideY * BODY_WIDTH * 0.5);

        double fraction = referenceEnergy > 0 ? fish.energy(i) / referenceEnergy : 1;
        scratch.set(STARVING).lerp(THRIVING, (float) clamp01(fraction));
        shapes.setColor(scratch);
        shapes.triangle(noseX, noseY, tailLeftX, tailLeftY, tailRightX, tailRightY);
    }

    private static double clamp01(double v) {
        return Math.max(0, Math.min(1, v));
    }

    void dispose() {
        shapes.dispose();
    }
}
