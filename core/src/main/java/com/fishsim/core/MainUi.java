package com.fishsim.core;

import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.utils.viewport.ScreenViewport;
import com.fishsim.sim.world.World;
import com.kotcrab.vis.ui.VisUI;
import com.kotcrab.vis.ui.widget.VisTable;
import com.kotcrab.vis.ui.widget.tabbedpane.Tab;
import com.kotcrab.vis.ui.widget.tabbedpane.TabbedPane;
import com.kotcrab.vis.ui.widget.tabbedpane.TabbedPaneAdapter;

/**
 * Assembles the VisUI panels (SPEC.md §7.3) into one {@link Stage}: the inspector docked on the
 * left (always visible — it's the panel you look at most, right after clicking a fish), and the
 * rest (population graph, traits, phylogenetic tree, event log, world controls) as tabs on the
 * right, since showing all of them at once would leave little room for the world view itself.
 *
 * The root table is explicitly {@link Touchable#childrenOnly}: it spans the whole screen for
 * layout purposes, but a click on the empty middle area (the world view) must fall through to
 * {@link AppInputProcessor}'s click-to-select instead of being swallowed by the root table just
 * because the point is technically within its full-screen bounds.
 */
final class MainUi {

    private final Stage stage;
    private final InspectorPanel inspectorPanel;
    private final PhylogeneticTreePanel phylogeneticTreePanel;
    private final EventLogPanel eventLogPanel;
    private final TraitsPanel traitsPanel;
    private final PopulationGraphChart populationChart;
    private final TabbedPane tabbedPane;
    private Tab phylogenyTab;

    MainUi(World world, ViewState viewState, BitmapFont font, Runnable onViewLineage) {
        VisUI.load();
        stage = new Stage(new ScreenViewport());

        VisTable root = new VisTable();
        root.setFillParent(true);
        root.setTouchable(Touchable.childrenOnly);
        stage.addActor(root);

        inspectorPanel = new InspectorPanel(world, viewState, onViewLineage);
        VisTable inspectorDock = new VisTable(true);
        inspectorDock.add(inspectorPanel).width(360).growY();

        populationChart = new PopulationGraphChart(world, font);
        traitsPanel = new TraitsPanel(world, viewState, font);
        phylogeneticTreePanel = new PhylogeneticTreePanel(world, viewState, font);
        eventLogPanel = new EventLogPanel();
        WorldControlsPanel worldControlsPanel = new WorldControlsPanel(world);

        VisTable contentContainer = new VisTable();
        tabbedPane = new TabbedPane();
        tabbedPane.addListener(new TabbedPaneAdapter() {
            @Override
            public void switchedTab(Tab tab) {
                contentContainer.clearChildren();
                contentContainer.add(tab.getContentTable()).grow();
            }
        });
        tabbedPane.add(simpleTab("Population", populationChart));
        tabbedPane.add(simpleTab("Traits", traitsPanel));
        phylogenyTab = simpleTab("Phylogeny", phylogeneticTreePanel);
        tabbedPane.add(phylogenyTab);
        tabbedPane.add(simpleTab("Events", eventLogPanel));
        tabbedPane.add(simpleTab("World Controls", worldControlsPanel));

        VisTable tabbedDock = new VisTable(true);
        tabbedDock.add(tabbedPane.getTable()).growX().row();
        tabbedDock.add(contentContainer).grow().row();

        root.add(inspectorDock).growY().width(370).top().left();
        root.add().grow(); // empty middle cell = the world view; must never consume touches (see class doc)
        root.add(tabbedDock).growY().width(420).top().right();
    }

    private static Tab simpleTab(String title, com.badlogic.gdx.scenes.scene2d.Actor content) {
        Table table = new Table();
        table.add(content).grow();
        return new Tab(false) {
            @Override
            public String getTabTitle() {
                return title;
            }

            @Override
            public Table getContentTable() {
                return table;
            }
        };
    }

    void switchToPhylogenyTab() {
        tabbedPane.switchTab(phylogenyTab);
    }

    void refresh(World world, ViewState viewState) {
        inspectorPanel.refresh(world, viewState);
        phylogeneticTreePanel.refresh(world, viewState);
        eventLogPanel.refresh(world.getSpeciesTracker());
        traitsPanel.refresh();
    }

    Stage getStage() {
        return stage;
    }

    void resize(int width, int height) {
        stage.getViewport().update(width, height, true);
    }

    void dispose() {
        populationChart.dispose();
        traitsPanel.dispose();
        phylogeneticTreePanel.dispose();
        stage.dispose();
        VisUI.dispose();
    }
}
