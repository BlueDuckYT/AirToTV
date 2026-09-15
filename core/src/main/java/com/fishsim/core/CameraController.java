package com.fishsim.core;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.math.MathUtils;

/** Pan (keyboard) and zoom (scroll wheel) for the world camera (SPEC.md §7.2). */
final class CameraController {

    private static final float PAN_UNITS_PER_SECOND = 500f;
    private static final float ZOOM_PER_SCROLL = 0.1f;
    private static final float MIN_ZOOM = 0.05f;
    private static final float MAX_ZOOM = 20f;

    private final OrthographicCamera camera;

    CameraController(OrthographicCamera camera) {
        this.camera = camera;
    }

    void update(float delta) {
        // Pan speed scales with zoom so it feels consistent whether zoomed in or out.
        float pan = PAN_UNITS_PER_SECOND * camera.zoom * delta;
        if (Gdx.input.isKeyPressed(Input.Keys.LEFT) || Gdx.input.isKeyPressed(Input.Keys.A)) {
            camera.position.x -= pan;
        }
        if (Gdx.input.isKeyPressed(Input.Keys.RIGHT) || Gdx.input.isKeyPressed(Input.Keys.D)) {
            camera.position.x += pan;
        }
        if (Gdx.input.isKeyPressed(Input.Keys.UP) || Gdx.input.isKeyPressed(Input.Keys.W)) {
            camera.position.y += pan;
        }
        if (Gdx.input.isKeyPressed(Input.Keys.DOWN) || Gdx.input.isKeyPressed(Input.Keys.S)) {
            camera.position.y -= pan;
        }
        camera.update();
    }

    void zoom(float scrollAmount) {
        camera.zoom = MathUtils.clamp(camera.zoom + scrollAmount * ZOOM_PER_SCROLL, MIN_ZOOM, MAX_ZOOM);
    }
}
