package com.fishsim.core;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.InputMultiplexer;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.math.Vector3;
import com.badlogic.gdx.utils.ScreenUtils;
import com.badlogic.gdx.utils.viewport.ScreenViewport;
import com.badlogic.gdx.utils.viewport.Viewport;
import com.fishsim.sim.config.ConfigLoader;
import com.fishsim.sim.config.SimConfig;
import com.fishsim.sim.fish.FishPopulation;
import com.fishsim.sim.genetics.Genome;
import com.fishsim.sim.profiling.Phase;
import com.fishsim.sim.time.FixedTimestepAccumulator;
import com.fishsim.sim.world.World;
import com.fishsim.sim.world.WorldSnapshot;

/**
 * {@link com.badlogic.gdx.ApplicationListener} shared by all platforms. Owns the {@link World}
 * and drives it at a fixed timestep (SPEC.md §3.2); never mutates world state except by calling
 * {@link World#step()} at tick boundaries, or through {@code World}'s own small, explicit
 * UI-command surface ({@code spawnFish}/{@code killFish}/{@code setBarrierActive}/snapshot —
 * SPEC.md §3.1, §7.3).
 */
public class FishSimApp extends ApplicationAdapter implements AppActions {

    /** Real-time budget per frame for {@link TimeControl.Mode#MAX}: run ticks, then render. */
    private static final long MAX_MODE_BUDGET_NANOS = 50_000_000L; // 50ms
    private static final double SELECTION_PICK_RADIUS_PIXELS = 20.0;

    private World world;
    private FixedTimestepAccumulator accumulator;
    private TimeControl timeControl;
    private ViewState viewState;

    private OrthographicCamera worldCamera;
    private Viewport worldViewport;
    private CameraController cameraController;

    private OrthographicCamera hudCamera;
    private WorldRenderer worldRenderer;
    private EnvironmentRenderer environmentRenderer;
    private AlgaeRenderer algaeRenderer;
    private FishRenderer fishRenderer;
    private OverlayRenderer overlayRenderer;
    private SpriteBatch batch;
    private BitmapFont font;

    private MainUi mainUi;
    private ScreenshotUtil screenshotUtil;
    private WorldSnapshot savedSnapshot;

    @Override
    public void create() {
        SimConfig config = ConfigLoader.load(ConfigLocator.find("default.json"));
        resolveMapImagePath(config);
        world = new World(config, config.seed);
        accumulator = new FixedTimestepAccumulator(config.tickRate, config.maxTicksPerFrame);
        timeControl = new TimeControl();
        viewState = new ViewState();

        worldCamera = new OrthographicCamera();
        worldViewport = new ScreenViewport(worldCamera);
        worldCamera.position.set((float) (config.worldWidth / 2), (float) (config.worldHeight / 2), 0);
        cameraController = new CameraController(worldCamera);

        hudCamera = new OrthographicCamera();

        worldRenderer = new WorldRenderer();
        environmentRenderer = new EnvironmentRenderer();
        algaeRenderer = new AlgaeRenderer();
        fishRenderer = new FishRenderer();
        overlayRenderer = new OverlayRenderer();
        batch = new SpriteBatch();
        font = new BitmapFont();
        screenshotUtil = new ScreenshotUtil();

        mainUi = new MainUi(world, viewState, font, this::onViewLineageRequested);

        InputMultiplexer multiplexer = new InputMultiplexer();
        multiplexer.addProcessor(mainUi.getStage());
        multiplexer.addProcessor(new AppInputProcessor(timeControl, cameraController, this));
        Gdx.input.setInputProcessor(multiplexer);
    }

    private void onViewLineageRequested() {
        mainUi.switchToPhylogenyTab();
    }

    /**
     * {@code environment.mapImage} in the JSON is repo-root-relative (e.g.
     * {@code configs/maps/default.png}), same as the main config file. But unlike the config
     * file's own path, {@code World} opens it directly with no cwd-search of its own (SPEC.md
     * §3.1: {@code sim} stays unaware of any of this) — and this app's working directory is
     * {@code assets/}, not the repo root (see {@code lwjgl3/build.gradle}'s {@code run.workingDir},
     * set for LibGDX's own internal-asset loading), so the relative path as written wouldn't
     * open correctly here even though it does for headless. Rewriting it to an absolute path
     * before constructing {@link World} fixes both.
     */
    private static void resolveMapImagePath(SimConfig config) {
        String mapImage = config.environment.mapImage;
        if (mapImage != null && !mapImage.isEmpty()) {
            config.environment.mapImage = ConfigLocator.findProjectRoot().resolve(mapImage).toString();
        }
    }

    @Override
    public void resize(int width, int height) {
        worldViewport.update(width, height);
        hudCamera.setToOrtho(false, width, height);
        mainUi.resize(width, height);
    }

    @Override
    public void render() {
        float delta = Gdx.graphics.getDeltaTime();
        float[] followTarget = followTargetOrNull();
        cameraController.update(delta, followTarget, viewState.cinematic);
        int ticksRunThisFrame = stepSimulation(delta);

        long renderStart = System.nanoTime();
        ScreenUtils.clear(0.05f, 0.08f, 0.12f, 1f);
        environmentRenderer.render(worldCamera, world.getEnvironment(), world.getConfig().worldWidth, world.getConfig().worldHeight);
        if (viewState.showFoodDensity) {
            algaeRenderer.render(worldCamera, world.getAlgae(), world.getConfig().algae.maxEnergyPerCell);
        }
        if (viewState.showTemperature) {
            overlayRenderer.renderTemperature(worldCamera, world.getEnvironment(), world.getConfig().worldWidth, world.getConfig().worldHeight);
        }
        worldRenderer.render(worldCamera, world.getConfig());
        if (viewState.showSpatialGrid) {
            overlayRenderer.renderSpatialGrid(worldCamera, world.getConfig().worldWidth, world.getConfig().worldHeight, world.getConfig().fish.spatialCellSize);
        }
        fishRenderer.render(worldCamera, world.getFish(), world.getConfig().fish.startingEnergy, world.getSpeciesTracker(), viewState, delta);
        if (viewState.showVisionCones) {
            overlayRenderer.renderVisionCones(worldCamera, world.getFish(), world.getConfig().fish, viewState);
        }

        if (!viewState.hideUi) {
            drawHud(ticksRunThisFrame);
            mainUi.refresh(world, viewState);
            mainUi.getStage().act(delta);
            mainUi.getStage().draw();
        }
        world.getProfiler().record(Phase.RENDERING, System.nanoTime() - renderStart);

        if (viewState.recording) {
            screenshotUtil.captureRecordingFrame();
        }
    }

    private float[] followTargetOrNull() {
        if (!viewState.followSelected || !viewState.hasSelection()) {
            return null;
        }
        int index = findFishIndex(viewState.selectedFishId);
        if (index < 0) {
            return null;
        }
        FishPopulation fish = world.getFish();
        return new float[]{(float) fish.x(index), (float) fish.y(index)};
    }

    private int stepSimulation(float delta) {
        switch (timeControl.mode()) {
            case PAUSED:
                accumulator.reset();
                if (timeControl.consumeStep()) {
                    world.step();
                    return 1;
                }
                return 0;
            case MAX:
                return stepUntilBudgetExhausted();
            default:
                int steps = accumulator.accumulate(delta, timeControl.speedMultiplier());
                for (int i = 0; i < steps; i++) {
                    world.step();
                }
                return steps;
        }
    }

    private int stepUntilBudgetExhausted() {
        long start = System.nanoTime();
        int ticks = 0;
        while (System.nanoTime() - start < MAX_MODE_BUDGET_NANOS) {
            world.step();
            ticks++;
        }
        return ticks;
    }

    private void drawHud(int ticksRunThisFrame) {
        hudCamera.update();
        batch.setProjectionMatrix(hudCamera.combined);
        batch.begin();
        String status = String.format("tick %d   mode %s   ticks/frame %d   fps %d   fish %d   species %d   system energy %.0f%s",
            world.getTick(), timeControl.mode(), ticksRunThisFrame, Gdx.graphics.getFramesPerSecond(),
            world.getFish().count(), world.getSpeciesTracker().livingSpeciesCount(), world.totalSystemEnergy(),
            viewState.recording ? "   [RECORDING]" : "");
        font.draw(batch, status, 10, Gdx.graphics.getHeight() - 10);
        font.draw(batch, "Space=pause .=step 1/2/3/4=speed M=max click=select F=follow C=cinematic O=color-mode "
                + "F1-F4=overlays F6=profiler Tab=hide-UI F12=screenshot F11=record F5/F9=snapshot Del=kill",
            10, 26);
        if (viewState.showProfiler) {
            drawProfilerOverlay();
        }
        batch.end();
    }

    /** SPEC.md §10: "a lightweight profiler overlay showing time spent in sensing, behavior, physics, ecology, speciation, and rendering." A text readout, not a graphical one — see docs/DECISIONS.md. */
    private void drawProfilerOverlay() {
        float y = Gdx.graphics.getHeight() - 30;
        for (Phase phase : Phase.values()) {
            font.draw(batch, String.format("%-14s %.3fms", phase.name().toLowerCase(), world.getProfiler().averageMillis(phase)), 10, y);
            y -= 16;
        }
    }

    private int findFishIndex(long fishId) {
        FishPopulation fish = world.getFish();
        for (int i = 0; i < fish.count(); i++) {
            if (fish.fishId(i) == fishId) {
                return i;
            }
        }
        return -1;
    }

    // --- AppActions ---

    @Override
    public void selectFishAtScreen(int screenX, int screenY) {
        Vector3 worldPoint = worldCamera.unproject(new Vector3(screenX, screenY, 0));
        FishPopulation fish = world.getFish();
        double pickRadius = SELECTION_PICK_RADIUS_PIXELS * worldCamera.zoom;
        double bestDist2 = pickRadius * pickRadius;
        long bestId = ViewState.NO_SELECTION;
        for (int i = 0; i < fish.count(); i++) {
            double dx = fish.x(i) - worldPoint.x;
            double dy = fish.y(i) - worldPoint.y;
            double d2 = dx * dx + dy * dy;
            if (d2 < bestDist2) {
                bestDist2 = d2;
                bestId = fish.fishId(i);
            }
        }
        if (bestId != ViewState.NO_SELECTION) {
            viewState.selectedFishId = bestId;
        } else {
            viewState.clearSelection();
        }
    }

    @Override
    public void toggleFollowSelected() {
        if (viewState.hasSelection()) {
            viewState.followSelected = !viewState.followSelected;
        }
    }

    @Override
    public void toggleCinematic() {
        viewState.cinematic = !viewState.cinematic;
    }

    @Override
    public void cycleColorMode() {
        ViewState.ColorMode[] modes = ViewState.ColorMode.values();
        viewState.colorMode = modes[(viewState.colorMode.ordinal() + 1) % modes.length];
    }

    @Override
    public void toggleFoodDensityOverlay() {
        viewState.showFoodDensity = !viewState.showFoodDensity;
    }

    @Override
    public void toggleTemperatureOverlay() {
        viewState.showTemperature = !viewState.showTemperature;
    }

    @Override
    public void toggleVisionConesOverlay() {
        viewState.showVisionCones = !viewState.showVisionCones;
    }

    @Override
    public void toggleSpatialGridOverlay() {
        viewState.showSpatialGrid = !viewState.showSpatialGrid;
    }

    @Override
    public void toggleProfilerOverlay() {
        viewState.showProfiler = !viewState.showProfiler;
    }

    @Override
    public void toggleHideUi() {
        viewState.hideUi = !viewState.hideUi;
    }

    @Override
    public void takeScreenshot() {
        screenshotUtil.takeScreenshot();
    }

    @Override
    public void toggleRecording() {
        viewState.recording = screenshotUtil.toggleRecording();
    }

    @Override
    public void saveSnapshot() {
        savedSnapshot = world.snapshot();
    }

    @Override
    public void restoreSnapshot() {
        if (savedSnapshot != null) {
            world.restoreSnapshot(savedSnapshot);
            viewState.clearSelection();
        }
    }

    @Override
    public void killSelectedFish() {
        if (viewState.hasSelection()) {
            world.killFish(viewState.selectedFishId);
            viewState.clearSelection();
        }
    }

    @Override
    public void dispose() {
        worldRenderer.dispose();
        environmentRenderer.dispose();
        algaeRenderer.dispose();
        fishRenderer.dispose();
        overlayRenderer.dispose();
        batch.dispose();
        font.dispose();
        mainUi.dispose();
    }
}
