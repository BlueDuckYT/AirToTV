package com.fishsim.core;

import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.fishsim.sim.fish.FishPopulation;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.species.Species;
import com.fishsim.sim.species.SpeciesTracker;
import com.fishsim.sim.world.World;
import com.kotcrab.vis.ui.widget.VisLabel;
import com.kotcrab.vis.ui.widget.VisScrollPane;
import com.kotcrab.vis.ui.widget.VisTable;
import com.kotcrab.vis.ui.widget.VisTextButton;

/**
 * Selected fish's full genome, energy, age, generation, species, parents, children count, kills,
 * current behavior state; follow/lineage/clone/kill buttons (SPEC.md §7.3). Reads {@link World}
 * and {@link ViewState} fresh every {@link #refresh}, rather than caching a fish index — indices
 * churn every tick (swap-remove), so the only stable handle is the selected fish's {@code fishId},
 * re-resolved to a current index each time.
 *
 * "Current behavior state" is a display heuristic (diet/energy thresholds against the genome),
 * not a recorded per-tick action — {@code FishSystem} doesn't track a discrete state machine, and
 * adding one purely for this label felt like the wrong direction to grow the sim for a cosmetic
 * readout (see docs/DECISIONS.md).
 */
final class InspectorPanel extends VisTable {

    private final VisLabel headerLabel = new VisLabel("No fish selected");
    private final VisLabel statsLabel = new VisLabel("");
    private final GenomeBarsTable genomeBars = new GenomeBarsTable();
    private final VisTextButton followButton = new VisTextButton("Follow");
    private final VisTextButton lineageButton = new VisTextButton("View Lineage");
    private final VisTextButton cloneButton = new VisTextButton("Clone");
    private final VisTextButton killButton = new VisTextButton("Kill");

    InspectorPanel(World world, ViewState viewState, Runnable onViewLineage) {
        super(true);
        top();
        add(headerLabel).left().row();
        add(statsLabel).left().row();

        VisTable buttons = new VisTable(true);
        buttons.add(followButton);
        buttons.add(lineageButton);
        buttons.add(cloneButton);
        buttons.add(killButton);
        add(buttons).left().padTop(4).padBottom(4).row();

        add(new VisScrollPane(genomeBars)).grow().row();

        followButton.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, com.badlogic.gdx.scenes.scene2d.Actor actor) {
                viewState.followSelected = !viewState.followSelected;
            }
        });
        lineageButton.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, com.badlogic.gdx.scenes.scene2d.Actor actor) {
                int index = findSelected(world, viewState);
                if (index >= 0) {
                    viewState.selectedSpeciesId = world.getFish().speciesId(index);
                    onViewLineage.run();
                }
            }
        });
        cloneButton.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, com.badlogic.gdx.scenes.scene2d.Actor actor) {
                int index = findSelected(world, viewState);
                if (index >= 0) {
                    FishPopulation fish = world.getFish();
                    double angle = Math.random() * Math.PI * 2;
                    double x = fish.x(index) + Math.cos(angle) * 10;
                    double y = fish.y(index) + Math.sin(angle) * 10;
                    world.spawnFish(x, y, fish.energy(index), fish.genome(index));
                }
            }
        });
        killButton.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, com.badlogic.gdx.scenes.scene2d.Actor actor) {
                if (viewState.hasSelection()) {
                    world.killFish(viewState.selectedFishId);
                    viewState.clearSelection();
                }
            }
        });
    }

    void refresh(World world, ViewState viewState) {
        int index = findSelected(world, viewState);
        if (index < 0) {
            headerLabel.setText(viewState.hasSelection() ? "Selected fish died" : "No fish selected — click a fish to inspect it");
            statsLabel.setText("");
            genomeBars.clearValues();
            followButton.setChecked(false);
            return;
        }

        FishPopulation fish = world.getFish();
        SpeciesTracker tracker = world.getSpeciesTracker();
        headerLabel.setText("Fish #" + fish.fishId(index));

        String speciesName = speciesName(tracker, fish.speciesId(index));
        String parents = fish.parentAId(index) == FishPopulation.NO_PARENT ? "none (founder)"
            : "#" + fish.parentAId(index) + (fish.parentBId(index) == FishPopulation.NO_PARENT ? "" : " + #" + fish.parentBId(index));

        statsLabel.setText(String.format(
            "energy %.1f   age %d   gen %d%nspecies: %s%nparents: %s%nchildren: %d   kills: %d%nstate: %s",
            fish.energy(index), fish.age(index), fish.generation(index), speciesName, parents,
            fish.childrenCount(index), fish.killCount(index), behaviorState(fish, index, world)));

        genomeBars.show(fish.genome(index));
        followButton.setChecked(viewState.followSelected);
    }

    private static String speciesName(SpeciesTracker tracker, int speciesId) {
        if (speciesId == FishPopulation.NO_SPECIES) {
            return "not yet classified";
        }
        for (Species species : tracker.allSpecies()) {
            if (species.id == speciesId) {
                return species.name + " (#" + species.id + ")";
            }
        }
        return "#" + speciesId;
    }

    private static String behaviorState(FishPopulation fish, int index, World world) {
        float diet = fish.genome(index).get(GeneRegistry.DIET_POSITION_INDEX);
        if (diet >= world.getConfig().fish.minCarnivoryToHunt) {
            return "hunting";
        }
        float threshold = fish.genome(index).get(GeneRegistry.REPRODUCTION_ENERGY_THRESHOLD_INDEX);
        if (fish.energy(index) >= threshold) {
            return "ready to breed";
        }
        return "foraging";
    }

    private static int findSelected(World world, ViewState viewState) {
        if (!viewState.hasSelection()) {
            return -1;
        }
        FishPopulation fish = world.getFish();
        for (int i = 0; i < fish.count(); i++) {
            if (fish.fishId(i) == viewState.selectedFishId) {
                return i;
            }
        }
        return -1;
    }
}
