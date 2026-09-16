package com.fishsim.core;

import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.scenes.scene2d.ui.Widget;

/**
 * Base for the custom-drawn charts SPEC.md §7.3 asks for (population graph, trait graph,
 * histogram, phylogenetic tree) — scene2d has no built-in charting widget, so these draw with a
 * {@link ShapeRenderer} instead of scene2d's usual {@link Batch}-only drawing. The standard
 * pattern for mixing the two inside one actor's {@code draw}: flush the batch, draw shapes against
 * the stage's own camera (so the shapes land in the right screen position regardless of where this
 * actor sits in the layout), then resume the batch so later actors draw normally.
 *
 * No scissor clipping: subclasses are expected to keep their own drawing within the
 * {@code (x, y, width, height)} rectangle handed to {@link #drawContent}, which is simpler and
 * avoids a dependency on exact {@code ScissorStack} call shapes; a chart drawing slightly past its
 * own bounds during a fast resize is a cosmetic non-issue, not a correctness one.
 */
abstract class ChartWidget extends Widget {

    private final ShapeRenderer shapes = new ShapeRenderer();
    private final Vector2 originScratch = new Vector2();

    @Override
    public void draw(Batch batch, float parentAlpha) {
        if (getStage() == null) {
            return;
        }
        originScratch.set(0, 0);
        localToStageCoordinates(originScratch);

        batch.end();
        shapes.setProjectionMatrix(getStage().getCamera().combined);
        drawContent(shapes, originScratch.x, originScratch.y, getWidth(), getHeight());
        batch.begin();
        drawLabels(batch, originScratch.x, originScratch.y, getWidth(), getHeight());
    }

    /** Draws this chart's content in stage (screen) space, within the given rectangle. Implementations open/close their own {@link ShapeRenderer} batches. */
    protected abstract void drawContent(ShapeRenderer shapes, float x, float y, float width, float height);

    /** Optional text overlay (axis numbers, legend), drawn with the resumed {@link Batch} after {@link #drawContent}. No-op by default. */
    protected void drawLabels(Batch batch, float x, float y, float width, float height) {
    }

    @Override
    public float getPrefWidth() {
        return 320f;
    }

    @Override
    public float getPrefHeight() {
        return 160f;
    }

    void dispose() {
        shapes.dispose();
    }
}
