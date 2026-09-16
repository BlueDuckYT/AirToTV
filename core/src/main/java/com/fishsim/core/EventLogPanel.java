package com.fishsim.core;

import com.fishsim.sim.species.SpeciesEvent;
import com.fishsim.sim.species.SpeciesTracker;
import com.kotcrab.vis.ui.widget.VisLabel;
import com.kotcrab.vis.ui.widget.VisScrollPane;
import com.kotcrab.vis.ui.widget.VisTable;

import java.util.List;

/** Notable phylogeny events — new species, extinction (SPEC.md §6/§7.3). */
final class EventLogPanel extends VisTable {

    private final VisTable logTable = new VisTable(true);
    private final VisScrollPane scrollPane;
    private int lastRenderedCount = 0;

    EventLogPanel() {
        super(true);
        logTable.top().left();
        scrollPane = new VisScrollPane(logTable);
        scrollPane.setScrollingDisabled(true, false);
        scrollPane.setFadeScrollBars(false);
        add(scrollPane).grow();
    }

    void refresh(SpeciesTracker tracker) {
        List<SpeciesEvent> events = tracker.events();
        if (events.size() == lastRenderedCount) {
            return;
        }
        for (int i = lastRenderedCount; i < events.size(); i++) {
            logTable.add(new VisLabel(events.get(i).toString())).left().row();
        }
        lastRenderedCount = events.size();
        scrollPane.layout();
        scrollPane.setScrollPercentY(1f);
    }
}
