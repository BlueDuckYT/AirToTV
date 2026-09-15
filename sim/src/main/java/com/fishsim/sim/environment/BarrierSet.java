package com.fishsim.sim.environment;

import com.fishsim.sim.config.BarrierSpec;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** All barriers in the world; a fixed list (barriers are created from config, not spawned/despawned at runtime). */
public final class BarrierSet {

    private final List<Barrier> barriers = new ArrayList<>();
    private final Map<String, Barrier> byId = new HashMap<>();

    public BarrierSet(List<BarrierSpec> specs) {
        for (BarrierSpec spec : specs) {
            Barrier barrier = new Barrier(spec);
            barriers.add(barrier);
            byId.put(barrier.id, barrier);
        }
    }

    /** Whether any active barrier occupies ({@code x}, {@code y}). Iterates a plain list — cheap for a handful of walls. */
    public boolean blocks(double x, double y) {
        for (int i = 0; i < barriers.size(); i++) {
            if (barriers.get(i).contains(x, y)) {
                return true;
            }
        }
        return false;
    }

    /** For scripting a vicariance event: split/reconnect a population by toggling a wall. */
    public void setActive(String barrierId, boolean active) {
        Barrier barrier = byId.get(barrierId);
        if (barrier == null) {
            throw new IllegalArgumentException("unknown barrier id: " + barrierId);
        }
        barrier.setActive(active);
    }

    public List<Barrier> barriers() {
        return Collections.unmodifiableList(barriers);
    }
}
