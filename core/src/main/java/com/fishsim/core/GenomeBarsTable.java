package com.fishsim.core;

import com.badlogic.gdx.scenes.scene2d.ui.Cell;
import com.fishsim.sim.genetics.GeneDef;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.genetics.Genome;
import com.kotcrab.vis.ui.widget.VisLabel;
import com.kotcrab.vis.ui.widget.VisProgressBar;
import com.kotcrab.vis.ui.widget.VisTable;

/**
 * A gene-by-gene readout with bars (SPEC.md §7.3 inspector: "selected fish's full genome
 * auto-generated from the registry, with bars showing value in range"). Reused by the inspector
 * panel (a living fish's genome) and the phylogenetic tree panel (a clicked species'
 * representative genome) — anywhere the UI needs to show "this genome" rather than "this fish".
 */
final class GenomeBarsTable extends VisTable {

    private final VisProgressBar[] bars = new VisProgressBar[GeneRegistry.STANDARD.size()];
    private final VisLabel[] valueLabels = new VisLabel[GeneRegistry.STANDARD.size()];

    GenomeBarsTable() {
        super(true);
        int index = 0;
        for (GeneDef gene : GeneRegistry.STANDARD.genes()) {
            VisLabel nameLabel = new VisLabel(gene.displayName);
            nameLabel.setEllipsis(true);
            VisProgressBar bar = new VisProgressBar(gene.min, gene.max, gene.range() / 200f, false);
            bar.setAnimateDuration(0f);
            bar.setDisabled(true);
            VisLabel valueLabel = new VisLabel("-");

            add(nameLabel).left().width(150).padRight(4);
            Cell<VisProgressBar> barCell = add(bar).width(130).padRight(4);
            barCell.fillX();
            add(valueLabel).width(45).row();

            bars[index] = bar;
            valueLabels[index] = valueLabel;
            index++;
        }
    }

    void show(Genome genome) {
        for (int i = 0; i < bars.length; i++) {
            bars[i].setValue(genome.get(i));
            valueLabels[i].setText(String.format("%.2f", genome.get(i)));
        }
    }

    void show(float[] genomeValues) {
        for (int i = 0; i < bars.length; i++) {
            bars[i].setValue(genomeValues[i]);
            valueLabels[i].setText(String.format("%.2f", genomeValues[i]));
        }
    }

    /** Resets every bar to its minimum with a blank value label — named to avoid colliding with {@link com.badlogic.gdx.scenes.scene2d.Group#clear()}. */
    void clearValues() {
        for (int i = 0; i < bars.length; i++) {
            bars[i].setValue(bars[i].getMinValue());
            valueLabels[i].setText("-");
        }
    }
}
