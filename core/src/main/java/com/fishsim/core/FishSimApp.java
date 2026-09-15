package com.fishsim.core;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.utils.ScreenUtils;
import com.badlogic.gdx.utils.viewport.ScreenViewport;
import com.badlogic.gdx.utils.viewport.Viewport;
import com.fishsim.sim.config.ConfigLoader;
import com.fishsim.sim.config.SimConfig;
import com.fishsim.sim.time.FixedTimestepAccumulator;
import com.fishsim.sim.world.World;

/**
 * {@link com.badlogic.gdx.ApplicationListener} shared by all platforms. Owns the {@link World}
 * and drives it at a fixed timestep (SPEC.md §3.2); never mutates world state except by calling
 * {@link World#step()} at tick boundaries (SPEC.md §3.1).
 */
public class FishSimApp extends ApplicationAdapter {

    /** Real-time budget per frame for {@link TimeControl.Mode#MAX}: run ticks, then render. */
    private static final long MAX_MODE_BUDGET_NANOS = 50_000_000L; // 50ms

    private World world;
    private FixedTimestepAccumulator accumulator;
    private TimeControl timeControl;

    private OrthographicCamera worldCamera;
    private Viewport worldViewport;
    private CameraController cameraController;

    private OrthographicCamera hudCamera;
    private WorldRenderer worldRenderer;
    private EnvironmentRenderer environmentRenderer;
    private AlgaeRenderer algaeRenderer;
    private FishRenderer fishRenderer;
    private SpriteBatch batch;
    private BitmapFont font;

    @Override
    public void create() {
        SimConfig config = ConfigLoader.load(ConfigLocator.find("default.json"));
        resolveMapImagePath(config);
        world = new World(config, config.seed);
        accumulator = new FixedTimestepAccumulator(config.tickRate, config.maxTicksPerFrame);
        timeControl = new TimeControl();

        worldCamera = new OrthographicCamera();
        worldViewport = new ScreenViewport(worldCamera);
        worldCamera.position.set((float) (config.worldWidth / 2), (float) (config.worldHeight / 2), 0);
        cameraController = new CameraController(worldCamera);

        hudCamera = new OrthographicCamera();

        Gdx.input.setInputProcessor(new AppInputProcessor(timeControl, cameraController));

        worldRenderer = new WorldRenderer();
        environmentRenderer = new EnvironmentRenderer();
        algaeRenderer = new AlgaeRenderer();
        fishRenderer = new FishRenderer();
        batch = new SpriteBatch();
        font = new BitmapFont();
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
    }

    @Override
    public void render() {
        float delta = Gdx.graphics.getDeltaTime();
        cameraController.update(delta);
        int ticksRunThisFrame = stepSimulation(delta);

        ScreenUtils.clear(0.05f, 0.08f, 0.12f, 1f);
        environmentRenderer.render(worldCamera, world.getEnvironment(), world.getConfig().worldWidth, world.getConfig().worldHeight);
        algaeRenderer.render(worldCamera, world.getAlgae(), world.getConfig().algae.maxEnergyPerCell);
        worldRenderer.render(worldCamera, world.getConfig());
        fishRenderer.render(worldCamera, world.getFish(), world.getConfig().fish.startingEnergy);
        drawHud(ticksRunThisFrame);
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
        String status = String.format("tick %d   mode %s   ticks/frame %d   fps %d   fish %d   system energy %.0f",
            world.getTick(), timeControl.mode(), ticksRunThisFrame, Gdx.graphics.getFramesPerSecond(),
            world.getFish().count(), world.totalSystemEnergy());
        font.draw(batch, status, 10, Gdx.graphics.getHeight() - 10);
        font.draw(batch, "Space=pause  .=step  1/2/3/4=1x/2x/5x/10x  M=max  WASD/arrows=pan  scroll=zoom",
            10, 26);
        batch.end();
    }

    @Override
    public void dispose() {
        worldRenderer.dispose();
        environmentRenderer.dispose();
        algaeRenderer.dispose();
        fishRenderer.dispose();
        batch.dispose();
        font.dispose();
    }
}
