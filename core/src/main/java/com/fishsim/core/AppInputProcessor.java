package com.fishsim.core;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;

/**
 * Keyboard shortcuts (SPEC.md §3.2/§7.2/§7.4) and click-to-select (SPEC.md §7.2). Registered
 * second in an {@code InputMultiplexer} behind the VisUI {@code Stage} (see {@link FishSimApp}),
 * so a click that lands on a UI panel is consumed there and never reaches world-click-select here.
 */
final class AppInputProcessor extends InputAdapter {

    private final TimeControl timeControl;
    private final CameraController cameraController;
    private final AppActions actions;

    AppInputProcessor(TimeControl timeControl, CameraController cameraController, AppActions actions) {
        this.timeControl = timeControl;
        this.cameraController = cameraController;
        this.actions = actions;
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
            case Input.Keys.F:
                actions.toggleFollowSelected();
                return true;
            case Input.Keys.C:
                actions.toggleCinematic();
                return true;
            case Input.Keys.O:
                actions.cycleColorMode();
                return true;
            case Input.Keys.F1:
                actions.toggleFoodDensityOverlay();
                return true;
            case Input.Keys.F2:
                actions.toggleTemperatureOverlay();
                return true;
            case Input.Keys.F3:
                actions.toggleVisionConesOverlay();
                return true;
            case Input.Keys.F4:
                actions.toggleSpatialGridOverlay();
                return true;
            case Input.Keys.F6:
                actions.toggleProfilerOverlay();
                return true;
            case Input.Keys.TAB:
                actions.toggleHideUi();
                return true;
            case Input.Keys.F12:
                actions.takeScreenshot();
                return true;
            case Input.Keys.F11:
                actions.toggleRecording();
                return true;
            case Input.Keys.F5:
                actions.saveSnapshot();
                return true;
            case Input.Keys.F9:
                actions.restoreSnapshot();
                return true;
            case Input.Keys.DEL:
            case Input.Keys.FORWARD_DEL:
                actions.killSelectedFish();
                return true;
            default:
                return false;
        }
    }

    @Override
    public boolean touchDown(int screenX, int screenY, int pointer, int button) {
        if (button == Input.Buttons.LEFT) {
            actions.selectFishAtScreen(screenX, screenY);
            return true;
        }
        return false;
    }

    @Override
    public boolean scrolled(float amountX, float amountY) {
        cameraController.zoom(amountY);
        return true;
    }
}
