package com.fishsim.core;

import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.fishsim.sim.species.Species;
import com.fishsim.sim.species.SpeciesTracker;
import com.fishsim.sim.world.World;
import com.kotcrab.vis.ui.widget.VisLabel;
import com.kotcrab.vis.ui.widget.VisScrollPane;
import com.kotcrab.vis.ui.widget.VisTable;

/** {@link PhylogeneticTreeChart} plus a details section showing whichever species was clicked. */
final class PhylogeneticTreePanel extends VisTable {

    private final VisLabel detailsLabel = new VisLabel("Click a branch to inspect a species");
    private final GenomeBarsTable genomeBars = new GenomeBarsTable();
    private final PhylogeneticTreeChart chart;

    PhylogeneticTreePanel(World world, ViewState viewState, BitmapFont font) {
        super(true);
        chart = new PhylogeneticTreeChart(world, viewState, font);
        add(chart).grow().row();
        add(detailsLabel).left().padTop(4).row();
        add(new VisScrollPane(genomeBars)).grow().row();
    }

    void dispose() {
        chart.dispose();
    }

    void refresh(World world, ViewState viewState) {
        SpeciesTracker tracker = world.getSpeciesTracker();
        Species selected = null;
        for (Species species : tracker.allSpecies()) {
            if (species.id == viewState.selectedSpeciesId) {
                selected = species;
                break;
            }
        }
        if (selected == null) {
            detailsLabel.setText("Click a branch to inspect a species");
            genomeBars.clearValues();
            return;
        }
        String status = selected.isExtinct() ? ("extinct at tick " + selected.extinctionTick()) : "alive";
        detailsLabel.setText(String.format("%s (#%d) — parent #%d, born tick %d, %s, peak pop %d, current pop %d",
            selected.name, selected.id, selected.parentSpeciesId, selected.birthTick, status,
            selected.peakPopulation(), selected.currentPopulation()));
        genomeBars.show(selected.representativeGenome());
    }
}
