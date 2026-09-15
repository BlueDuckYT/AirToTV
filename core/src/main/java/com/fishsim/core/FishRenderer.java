package com.fishsim.core;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.fishsim.sim.fish.FishPopulation;
import com.fishsim.sim.genetics.GeneRegistry;

/**
 * Draws each fish procedurally from its genes (SPEC.md §7.1): body size from the body-length
 * gene (also its mass), and color hue from the body-hue gene, so two fish with different
 * genomes look different at a glance. Saturation/brightness are dimmed toward grey as energy
 * runs out, so starvation is still visible at a glance. A triangle pointing along velocity is
 * a placeholder for real fish silhouettes (fins, eyes, pattern) — those need more morphology
 * genes than Milestone 3 introduces.
 */
final class FishRenderer {

    private static final float REFERENCE_BODY_LENGTH_GENE = 1.0f; // registry default; ~"normal" size
    private static final float BODY_LENGTH_PIXELS = 8f;
    private static final float BODY_WIDTH_PIXELS = 4f;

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

        // Body length gene doubles as mass (see FishPopulation); use it directly for draw scale
        // so bigger/smaller fish are visibly bigger/smaller, not just heavier.
        float sizeScale = (float) (fish.mass(i) / REFERENCE_BODY_LENGTH_GENE);
        float bodyLength = BODY_LENGTH_PIXELS * sizeScale;
        float bodyWidth = BODY_WIDTH_PIXELS * sizeScale;

        float noseX = (float) (x + headX * bodyLength * 0.6);
        float noseY = (float) (y + headY * bodyLength * 0.6);
        float tailLeftX = (float) (x - headX * bodyLength * 0.4 + sideX * bodyWidth * 0.5);
        float tailLeftY = (float) (y - headY * bodyLength * 0.4 + sideY * bodyWidth * 0.5);
        float tailRightX = (float) (x - headX * bodyLength * 0.4 - sideX * bodyWidth * 0.5);
        float tailRightY = (float) (y - headY * bodyLength * 0.4 - sideY * bodyWidth * 0.5);

        float hue = fish.genome(i).get(GeneRegistry.BODY_HUE_INDEX);
        double energyFraction = referenceEnergy > 0 ? fish.energy(i) / referenceEnergy : 1;
        float healthiness = (float) clamp01(energyFraction);
        // Starving fish fade toward grey rather than changing hue, so color stays a genome
        // signal and energy stays a separate, readable brightness/saturation signal.
        hsvToRgb(hue * 360f, 0.25f + 0.65f * healthiness, 0.35f + 0.65f * healthiness, scratch);
        shapes.setColor(scratch);
        shapes.triangle(noseX, noseY, tailLeftX, tailLeftY, tailRightX, tailRightY);
    }

    private static void hsvToRgb(float hueDegrees, float saturation, float value, Color out) {
        float c = value * saturation;
        float h = (hueDegrees % 360f) / 60f;
        float xComponent = c * (1 - Math.abs(h % 2 - 1));
        float r, g, b;
        if (h < 1) {
            r = c;
            g = xComponent;
            b = 0;
        } else if (h < 2) {
            r = xComponent;
            g = c;
            b = 0;
        } else if (h < 3) {
            r = 0;
            g = c;
            b = xComponent;
        } else if (h < 4) {
            r = 0;
            g = xComponent;
            b = c;
        } else if (h < 5) {
            r = xComponent;
            g = 0;
            b = c;
        } else {
            r = c;
            g = 0;
            b = xComponent;
        }
        float m = value - c;
        out.set(r + m, g + m, b + m, 1f);
    }

    private static double clamp01(double v) {
        return Math.max(0, Math.min(1, v));
    }

    void dispose() {
        shapes.dispose();
    }
}
