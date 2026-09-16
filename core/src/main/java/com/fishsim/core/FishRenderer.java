package com.fishsim.core;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.fishsim.sim.fish.FishPopulation;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.species.Species;
import com.fishsim.sim.species.SpeciesTracker;

/**
 * Draws each fish procedurally from its genes (SPEC.md §7.1). Two rendering paths:
 *
 * <ul>
 *   <li><b>Detailed</b> (zoomed in, population below {@link #LOD_POPULATION_THRESHOLD}): a cached
 *       animated sprite from {@link FishSpriteCache} (body shape from mouth/armor/spines/toxicity
 *       genes, swim animation from a tail-sway phase driven by speed), scaled by {@code bodyLength}
 *       and tinted by the current color mode.</li>
 *   <li><b>Simple</b> (zoomed out, or high fish count): a flat-colored triangle via
 *       {@link ShapeRenderer}, one draw call worth of geometry per fish instead of a batched sprite
 *       draw — SPEC.md §7.1's explicit LOD requirement ("simple colored shapes ... when zoomed out
 *       or at very high counts").</li>
 * </ul>
 */
final class FishRenderer {

    private static final float REFERENCE_BODY_LENGTH_GENE = 1.0f;
    private static final float BODY_LENGTH_PIXELS = 8f;
    private static final float BODY_WIDTH_PIXELS = 4f;
    private static final float SPRITE_SCALE = 0.55f; // world units per sprite-sheet pixel, at reference body length
    private static final float ANIMATION_CYCLES_PER_SECOND = 1.4f;
    private static final float LOD_ZOOM_THRESHOLD = 2.2f;
    private static final int LOD_POPULATION_THRESHOLD = 1500;
    private static final Color SELECTION_COLOR = new Color(1f, 1f, 1f, 0.9f);

    private final ShapeRenderer shapes = new ShapeRenderer();
    private final SpriteBatch batch = new SpriteBatch();
    private final FishSpriteCache spriteCache = new FishSpriteCache();
    private final Color scratch = new Color();
    private float elapsedSeconds = 0f;

    void render(OrthographicCamera camera, FishPopulation fish, double referenceEnergy, SpeciesTracker speciesTracker,
                ViewState viewState, float delta) {
        elapsedSeconds += delta;
        boolean detailed = camera.zoom < LOD_ZOOM_THRESHOLD && fish.count() < LOD_POPULATION_THRESHOLD;

        if (detailed) {
            batch.setProjectionMatrix(camera.combined);
            batch.begin();
            for (int i = 0; i < fish.count(); i++) {
                drawDetailedFish(fish, i, referenceEnergy, speciesTracker, viewState);
            }
            batch.end();
        } else {
            shapes.setProjectionMatrix(camera.combined);
            shapes.begin(ShapeRenderer.ShapeType.Filled);
            for (int i = 0; i < fish.count(); i++) {
                drawSimpleFish(fish, i, referenceEnergy, speciesTracker, viewState);
            }
            shapes.end();
        }

        if (viewState.hasSelection()) {
            drawSelectionHighlight(camera, fish, viewState);
        }
    }

    private void drawDetailedFish(FishPopulation fish, int i, double referenceEnergy, SpeciesTracker speciesTracker, ViewState viewState) {
        double vx = fish.vx(i);
        double vy = fish.vy(i);
        double speed = Math.hypot(vx, vy);
        float headingDeg = speed > 1e-6 ? (float) Math.toDegrees(Math.atan2(vy, vx)) : 0f;

        TextureRegion[] frames = spriteCache.framesFor(fish.genome(i));
        // Phase offset by fish index so a school doesn't sway in perfect lockstep; frequency
        // scales with speed so a stationary fish's tail settles instead of endlessly flapping.
        float speedFactor = (float) Math.min(1.5, 0.3 + speed / 20.0);
        float phase = (elapsedSeconds * ANIMATION_CYCLES_PER_SECOND * speedFactor + i * 0.37f) % 1f;
        int frameIndex = ((int) (phase * FishSpriteCache.FRAME_COUNT)) % FishSpriteCache.FRAME_COUNT;
        TextureRegion frame = frames[frameIndex];

        float sizeScale = (float) (fish.mass(i) / REFERENCE_BODY_LENGTH_GENE);
        float w = frame.getRegionWidth() * SPRITE_SCALE * sizeScale;
        float h = frame.getRegionHeight() * SPRITE_SCALE * sizeScale;

        colorFor(fish, i, referenceEnergy, speciesTracker, viewState, scratch);
        batch.setColor(scratch);
        batch.draw(frame, (float) fish.x(i) - w / 2, (float) fish.y(i) - h / 2, w / 2, h / 2, w, h, 1f, 1f, headingDeg);
    }

    private void drawSimpleFish(FishPopulation fish, int i, double referenceEnergy, SpeciesTracker speciesTracker, ViewState viewState) {
        double x = fish.x(i);
        double y = fish.y(i);
        double vx = fish.vx(i);
        double vy = fish.vy(i);
        double speed = Math.hypot(vx, vy);
        double headX = speed > 1e-6 ? vx / speed : 1;
        double headY = speed > 1e-6 ? vy / speed : 0;
        double sideX = -headY;
        double sideY = headX;

        float sizeScale = (float) (fish.mass(i) / REFERENCE_BODY_LENGTH_GENE);
        float bodyLength = BODY_LENGTH_PIXELS * sizeScale;
        float bodyWidth = BODY_WIDTH_PIXELS * sizeScale;

        float noseX = (float) (x + headX * bodyLength * 0.6);
        float noseY = (float) (y + headY * bodyLength * 0.6);
        float tailLeftX = (float) (x - headX * bodyLength * 0.4 + sideX * bodyWidth * 0.5);
        float tailLeftY = (float) (y - headY * bodyLength * 0.4 + sideY * bodyWidth * 0.5);
        float tailRightX = (float) (x - headX * bodyLength * 0.4 - sideX * bodyWidth * 0.5);
        float tailRightY = (float) (y - headY * bodyLength * 0.4 - sideY * bodyWidth * 0.5);

        colorFor(fish, i, referenceEnergy, speciesTracker, viewState, scratch);
        shapes.setColor(scratch);
        shapes.triangle(noseX, noseY, tailLeftX, tailLeftY, tailRightX, tailRightY);
    }

    /** SPEC.md §7.2: natural (bodyHue), species (that fish's species color), or diet (green->red) color overlays. */
    private void colorFor(FishPopulation fish, int i, double referenceEnergy, SpeciesTracker speciesTracker,
                           ViewState viewState, Color out) {
        double energyFraction = referenceEnergy > 0 ? fish.energy(i) / referenceEnergy : 1;
        float healthiness = (float) clamp01(energyFraction);
        float saturation = 0.25f + 0.65f * healthiness;
        float value = 0.35f + 0.65f * healthiness;

        switch (viewState.colorMode) {
            case SPECIES: {
                int speciesId = fish.speciesId(i);
                float hue = 0.55f;
                if (speciesId != FishPopulation.NO_SPECIES) {
                    for (Species species : speciesTracker.allSpecies()) {
                        if (species.id == speciesId) {
                            hue = species.colorHue;
                            break;
                        }
                    }
                }
                HsvColor.toRgb(hue * 360f, saturation, value, out);
                return;
            }
            case DIET: {
                float diet = fish.genome(i).get(GeneRegistry.DIET_POSITION_INDEX);
                // Green (herbivore) -> red (carnivore): hue 120 down to 0 degrees.
                HsvColor.toRgb((1f - diet) * 120f, saturation, value, out);
                return;
            }
            case NATURAL:
            default: {
                float hue = fish.genome(i).get(GeneRegistry.BODY_HUE_INDEX);
                HsvColor.toRgb(hue * 360f, saturation, value, out);
            }
        }
    }

    private void drawSelectionHighlight(OrthographicCamera camera, FishPopulation fish, ViewState viewState) {
        for (int i = 0; i < fish.count(); i++) {
            if (fish.fishId(i) != viewState.selectedFishId) {
                continue;
            }
            float sizeScale = (float) (fish.mass(i) / REFERENCE_BODY_LENGTH_GENE);
            float radius = (BODY_LENGTH_PIXELS * sizeScale) * 0.9f + 3f;
            shapes.setProjectionMatrix(camera.combined);
            shapes.begin(ShapeRenderer.ShapeType.Line);
            shapes.setColor(SELECTION_COLOR);
            shapes.circle((float) fish.x(i), (float) fish.y(i), radius, 20);
            shapes.end();
            return;
        }
    }

    private static double clamp01(double v) {
        return Math.max(0, Math.min(1, v));
    }

    void dispose() {
        shapes.dispose();
        batch.dispose();
        spriteCache.dispose();
    }
}
