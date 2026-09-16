package com.fishsim.core;

/**
 * Everything a keypress or click can trigger in {@link FishSimApp} (SPEC.md §7.2 overlays/camera,
 * §7.3 inspector actions, §7.4 video features), implemented by {@link FishSimApp} and invoked by
 * {@link AppInputProcessor}. A callback interface rather than handing the processor a raw
 * {@code FishSimApp} reference, so the input-handling class only sees the specific actions it's
 * allowed to trigger, not the app's internals.
 */
interface AppActions {

    /** Selects the fish nearest the given screen coordinates, within a small pick radius; clears selection if none is close enough. */
    void selectFishAtScreen(int screenX, int screenY);

    void toggleFollowSelected();

    void toggleCinematic();

    void cycleColorMode();

    void toggleFoodDensityOverlay();

    void toggleTemperatureOverlay();

    void toggleVisionConesOverlay();

    void toggleSpatialGridOverlay();

    void toggleProfilerOverlay();

    void toggleHideUi();

    void takeScreenshot();

    void toggleRecording();

    void saveSnapshot();

    void restoreSnapshot();

    void killSelectedFish();
}
