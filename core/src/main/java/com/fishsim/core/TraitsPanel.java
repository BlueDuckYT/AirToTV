package com.fishsim.core;

import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.fishsim.sim.genetics.GeneDef;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.world.World;
import com.kotcrab.vis.ui.widget.VisCheckBox;
import com.kotcrab.vis.ui.widget.VisLabel;
import com.kotcrab.vis.ui.widget.VisSelectBox;
import com.kotcrab.vis.ui.widget.VisTable;

/**
 * Groups {@link TraitGraphChart} and {@link HistogramChart} under one shared gene selector
 * (SPEC.md §7.3: trait graph + histogram both examine "any selected gene") — one dropdown drives
 * both panels instead of duplicating the control.
 */
final class TraitsPanel extends VisTable {

    private final ViewState viewState;
    private final VisSelectBox<String> geneSelect = new VisSelectBox<>();
    private final TraitGraphChart traitGraphChart;
    private final HistogramChart histogramChart;

    TraitsPanel(World world, ViewState viewState, BitmapFont font) {
        super(true);
        this.viewState = viewState;

        com.badlogic.gdx.utils.Array<String> names = new com.badlogic.gdx.utils.Array<>();
        for (GeneDef gene : GeneRegistry.STANDARD.genes()) {
            names.add(gene.displayName);
        }
        geneSelect.setItems(names);
        geneSelect.setSelectedIndex(viewState.selectedGeneIndex);
        geneSelect.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                viewState.selectedGeneIndex = geneSelect.getSelectedIndex();
            }
        });

        VisCheckBox perSpeciesCheck = new VisCheckBox("Per-species snapshot (trait graph)");
        perSpeciesCheck.setChecked(viewState.traitPerSpeciesSnapshot);
        perSpeciesCheck.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                viewState.traitPerSpeciesSnapshot = perSpeciesCheck.isChecked();
            }
        });

        VisTable header = new VisTable(true);
        header.add(new VisLabel("Gene:"));
        header.add(geneSelect).width(200);
        header.add(perSpeciesCheck).padLeft(12);
        add(header).left().row();

        traitGraphChart = new TraitGraphChart(world, viewState, font);
        histogramChart = new HistogramChart(world, viewState, font);
        add(traitGraphChart).grow().padTop(4).row();
        add(histogramChart).grow().padTop(4).row();
    }

    void refresh() {
        if (geneSelect.getSelectedIndex() != viewState.selectedGeneIndex) {
            geneSelect.setSelectedIndex(viewState.selectedGeneIndex);
        }
    }

    void dispose() {
        traitGraphChart.dispose();
        histogramChart.dispose();
    }
}
