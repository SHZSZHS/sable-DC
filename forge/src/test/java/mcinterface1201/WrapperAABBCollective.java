package mcinterface1201;

import minecrafttransportsimulator.baseclasses.BoundingBox;

import java.util.Set;

/**
 * Test-only stand-in for MTS's multipart collision composite.
 */
public class WrapperAABBCollective {

    private final Set<BoundingBox> boxes;

    public WrapperAABBCollective(final Set<BoundingBox> boxes) {
        this.boxes = boxes;
    }

    public Set<BoundingBox> getBoxes() {
        return this.boxes;
    }
}
