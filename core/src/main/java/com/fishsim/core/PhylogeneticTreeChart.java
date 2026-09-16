package com.fishsim.core;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.fishsim.sim.species.Species;
import com.fishsim.sim.world.World;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Species tree with branch lengths by time, colored by species, click to inspect (SPEC.md §7.3).
 * Row assignment is a pre-order depth-first walk of the parent/child tree (every species has
 * exactly one parent — {@link Species#parentSpeciesId}, or none for a founder lineage — so this is
 * a real tree, not a general graph), which keeps each subtree's rows contiguous and near its
 * parent's row without needing a general tree-layout algorithm.
 */
final class PhylogeneticTreeChart extends ChartWidget {

    private final World world;
    private final ViewState viewState;
    private final BitmapFont font;
    private final Color scratch = new Color();

    private List<Species> orderedSpecies = Collections.emptyList();
    private int[] rowById = new int[0];
    private long minTick;
    private long maxTick;

    PhylogeneticTreeChart(World world, ViewState viewState, BitmapFont font) {
        this.world = world;
        this.viewState = viewState;
        this.font = font;
        addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                handleClick(y);
            }
        });
    }

    private void handleClick(float localY) {
        if (orderedSpecies.isEmpty() || getHeight() <= 0) {
            return;
        }
        float rowHeight = getHeight() / orderedSpecies.size();
        int row = (int) (localY / rowHeight);
        row = Math.max(0, Math.min(orderedSpecies.size() - 1, row));
        viewState.selectedSpeciesId = orderedSpecies.get(row).id;
    }

    @Override
    protected void drawContent(ShapeRenderer shapes, float x, float y, float width, float height) {
        List<Species> all = world.getSpeciesTracker().allSpecies();
        if (all.isEmpty()) {
            orderedSpecies = Collections.emptyList();
            return;
        }
        layoutRows(all);

        minTick = Long.MAX_VALUE;
        for (Species s : all) {
            minTick = Math.min(minTick, s.birthTick);
        }
        maxTick = Math.max(world.getTick(), minTick + 1);

        int rowCount = orderedSpecies.size();
        float rowHeight = height / rowCount;

        shapes.begin(ShapeRenderer.ShapeType.Line);
        for (int row = 0; row < rowCount; row++) {
            Species s = orderedSpecies.get(row);
            float rowY = y + row * rowHeight + rowHeight * 0.5f;
            float startX = x + mapTick(s.birthTick, width);
            long endTick = s.isExtinct() ? s.extinctionTick() : maxTick;
            float endX = x + mapTick(endTick, width);

            float brightness = s.id == viewState.selectedSpeciesId ? 1f : 0.7f;
            HsvColor.toRgb(s.colorHue * 360f, 0.7f, brightness, scratch);
            shapes.setColor(scratch);
            shapes.line(startX, rowY, Math.max(startX + 1, endX), rowY);

            if (s.parentSpeciesId != Species.NO_PARENT && s.parentSpeciesId < rowById.length) {
                int parentRow = rowById[s.parentSpeciesId];
                float parentY = y + parentRow * rowHeight + rowHeight * 0.5f;
                shapes.line(startX, rowY, startX, parentY);
            }
        }
        shapes.end();
    }

    private float mapTick(long tick, float width) {
        return (float) ((tick - minTick) / (double) Math.max(1, maxTick - minTick)) * width;
    }

    private void layoutRows(List<Species> all) {
        Map<Integer, List<Species>> childrenOf = new HashMap<>();
        List<Species> roots = new ArrayList<>();
        for (Species s : all) {
            if (s.parentSpeciesId == Species.NO_PARENT) {
                roots.add(s);
            } else {
                childrenOf.computeIfAbsent(s.parentSpeciesId, k -> new ArrayList<>()).add(s);
            }
        }

        List<Species> ordered = new ArrayList<>(all.size());
        int[] rowByIdLocal = new int[all.size()];
        Deque<Species> stack = new ArrayDeque<>();
        for (int i = roots.size() - 1; i >= 0; i--) {
            stack.push(roots.get(i));
        }
        while (!stack.isEmpty()) {
            Species s = stack.pop();
            rowByIdLocal[s.id] = ordered.size();
            ordered.add(s);
            List<Species> children = childrenOf.get(s.id);
            if (children != null) {
                for (int i = children.size() - 1; i >= 0; i--) {
                    stack.push(children.get(i));
                }
            }
        }
        orderedSpecies = ordered;
        rowById = rowByIdLocal;
    }

    @Override
    protected void drawLabels(Batch batch, float x, float y, float width, float height) {
        font.setColor(Color.WHITE);
        font.draw(batch, orderedSpecies.size() + " species ever recorded — click a branch to inspect it",
            x + 2, y + height - 2);
    }
}
