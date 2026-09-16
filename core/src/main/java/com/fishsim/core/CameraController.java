package com.fishsim.core;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.math.MathUtils;

/**
 * Pan (keyboard) and zoom (scroll wheel) for the world camera (SPEC.md §7.2), plus a smooth
 * follow mode (SPEC.md §7.4: "cinematic camera, smooth follow") used when a fish is selected and
 * "follow" is enabled. Manual panning (WASD/arrows) cancels follow for that frame instead of
 * fighting it — pressing a pan key is a clear signal the user wants to look elsewhere.
 */
final class CameraController {

    private static final float PAN_UNITS_PER_SECOND = 500f;
    private static final float ZOOM_PER_SCROLL = 0.1f;
    private static final float MIN_ZOOM = 0.05f;
    private static final float MAX_ZOOM = 20f;
    /** Fraction of the remaining distance to the follow target closed per second (exponential smoothing). */
    private static final float FOLLOW_SMOOTHING = 4f;
    /** Cinematic idle drift: slow, lazy circling so a fixed shot still reads as "alive" on video. */
    private static final float CINEMATIC_DRIFT_RADIUS = 60f;
    private static final float CINEMATIC_DRIFT_PERIOD_SECONDS = 40f;

    private final OrthographicCamera camera;
    private float cinematicPhase = 0f;

    CameraController(OrthographicCamera camera) {
        this.camera = camera;
    }

    /**
     * @param followTarget world-space position to smoothly center on, or {@code null} for free
     *                      camera control.
     */
    void update(float delta, float[] followTarget, boolean cinematic) {
        boolean manualPan = handlePanInput(delta);

        if (followTarget != null && !manualPan) {
            float t = 1f - (float) Math.exp(-FOLLOW_SMOOTHING * delta);
            camera.position.x += (followTarget[0] - camera.position.x) * t;
            camera.position.y += (followTarget[1] - camera.position.y) * t;
        } else if (cinematic && followTarget == null) {
            cinematicPhase += delta / CINEMATIC_DRIFT_PERIOD_SECONDS;
            camera.position.x += MathUtils.cos(cinematicPhase * MathUtils.PI2) * CINEMATIC_DRIFT_RADIUS * delta / CINEMATIC_DRIFT_PERIOD_SECONDS;
            camera.position.y += MathUtils.sin(cinematicPhase * MathUtils.PI2) * CINEMATIC_DRIFT_RADIUS * delta / CINEMATIC_DRIFT_PERIOD_SECONDS;
        }
        camera.update();
    }

    /** @return true if a pan key was actually pressed this frame (used to yield priority away from follow). */
    private boolean handlePanInput(float delta) {
        float pan = PAN_UNITS_PER_SECOND * camera.zoom * delta;
        boolean moved = false;
        if (Gdx.input.isKeyPressed(Input.Keys.LEFT) || Gdx.input.isKeyPressed(Input.Keys.A)) {
            camera.position.x -= pan;
            moved = true;
        }
        if (Gdx.input.isKeyPressed(Input.Keys.RIGHT) || Gdx.input.isKeyPressed(Input.Keys.D)) {
            camera.position.x += pan;
            moved = true;
        }
        if (Gdx.input.isKeyPressed(Input.Keys.UP) || Gdx.input.isKeyPressed(Input.Keys.W)) {
            camera.position.y += pan;
            moved = true;
        }
        if (Gdx.input.isKeyPressed(Input.Keys.DOWN) || Gdx.input.isKeyPressed(Input.Keys.S)) {
            camera.position.y -= pan;
            moved = true;
        }
        return moved;
    }

    void zoom(float scrollAmount) {
        camera.zoom = MathUtils.clamp(camera.zoom + scrollAmount * ZOOM_PER_SCROLL, MIN_ZOOM, MAX_ZOOM);
    }
}
