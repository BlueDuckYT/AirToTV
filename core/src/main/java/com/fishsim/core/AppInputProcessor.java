package com.fishsim.core;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;

/**
 * Keyboard shortcuts for time control (SPEC.md §3.2 / §7.2):
 * Space = pause/resume, . = step one tick (while paused), 1/2/3/4 = 1x/2x/5x/10x, M = Max.
 * Scroll wheel zoom is handled here too since LibGDX delivers it through the same InputProcessor.
 */
final class AppInputProcessor extends InputAdapter {

    private final TimeControl timeControl;
    private final CameraController cameraController;

    AppInputProcessor(TimeControl timeControl, CameraController cameraController) {
        this.timeControl = timeControl;
        this.cameraController = cameraController;
    }

    @Override
    public boolean keyDown(int keycode) {
        switch (keycode) {
            case Input.Keys.SPACE:
                timeControl.togglePause();
                return true;
            case Input.Keys.PERIOD:
                timeControl.setMode(TimeControl.Mode.PAUSED);
                timeControl.requestStep();
                return true;
            case Input.Keys.NUM_1:
                timeControl.setMode(TimeControl.Mode.X1);
                return true;
            case Input.Keys.NUM_2:
                timeControl.setMode(TimeControl.Mode.X2);
                return true;
            case Input.Keys.NUM_3:
                timeControl.setMode(TimeControl.Mode.X5);
                return true;
            case Input.Keys.NUM_4:
                timeControl.setMode(TimeControl.Mode.X10);
                return true;
            case Input.Keys.M:
                timeControl.setMode(TimeControl.Mode.MAX);
                return true;
            default:
                return false;
        }
    }

    @Override
    public boolean scrolled(float amountX, float amountY) {
        cameraController.zoom(amountY);
        return true;
    }
}
