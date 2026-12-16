package dev.ryanhcode.sable.neoforge.compatibility.mts;

import mcinterface1201.BuilderEntityExisting;
import mcinterface1201.WrapperAABBCollective;
import minecrafttransportsimulator.baseclasses.BoundingBox;
import minecrafttransportsimulator.entities.instances.EntityVehicleF_Physics;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Locks the reflective MTS contract used by the optional collision bridge. The
 * test-only {@code mcinterface1201} / {@code minecrafttransportsimulator}
 * classes mirror the field layout of MTS 1.20.1 and are never packaged.
 */
class MtsVehicleReflectionTest {

    @Test
    void readsRealMultipartBoxesInsteadOfTheTinyEntityHitbox() {
        final Set<BoundingBox> boxes = new LinkedHashSet<>();
        // Quad-like body: two large boxes plus one tiny interaction box.
        boxes.add(new BoundingBox(0.0D, 0.55D, 1.25D, 0.425D, 0.2D, 0.425D));
        boxes.add(new BoundingBox(0.0D, 0.55D, 0.0D, 0.425D, 0.2D, 0.425D));
        boxes.add(new BoundingBox(0.0D, 0.95D, 0.95D, 0.04D, 0.04D, 0.04D));
        // Part-slot box: no JSON definition, must never become a body collider.
        boxes.add(new BoundingBox(null, 0.0D, 0.6D, 0.6D, 0.35D, 0.35D, 0.35D));

        final EntityVehicleF_Physics vehicle = new EntityVehicleF_Physics();
        vehicle.currentMass = 320.0D;

        final BuilderEntityExisting builder = new BuilderEntityExisting(
                vehicle, new WrapperAABBCollective(boxes));

        assertTrue(MtsVehicleReflection.isVehicleBuilder(builder));

        final MtsVehicleReflection.VehicleSnapshot snapshot = MtsVehicleReflection.snapshot(builder);
        assertNotNull(snapshot);
        assertEquals(2, snapshot.boxes().size(), "interaction-size boxes must be skipped");
        assertEquals(320.0D, snapshot.mass(), 1.0E-9D);

        final MtsVehicleReflection.VehicleBox largest = snapshot.boxes().get(0);
        assertEquals(0.425D, largest.halfWidth(), 1.0E-9D);
        assertEquals(0.2D, largest.halfHeight(), 1.0E-9D);
        assertTrue(largest.volume() > 0.05D);
    }

    @Test
    void rejectsNonVehicleMultipartBuilders() {
        final BuilderEntityExisting builder = new BuilderEntityExisting(
                new Object(), new WrapperAABBCollective(Set.of()));

        assertTrue(MtsVehicleReflection.isBuilder(builder));
        assertFalse(MtsVehicleReflection.isVehicleBuilder(builder));
        assertNull(MtsVehicleReflection.snapshot(builder));
    }

    @Test
    void motionIsWrittenThroughMtsSpeedFactor() {
        final EntityVehicleF_Physics vehicle = new EntityVehicleF_Physics();
        final BuilderEntityExisting builder = new BuilderEntityExisting(
                vehicle, new WrapperAABBCollective(Set.of()));

        assertTrue(MtsVehicleReflection.addVehicleMotion(builder, 0.25D, -0.125D, 0.5D));
        assertEquals(0.25D, vehicle.motion.x, 1.0E-9D);
        assertEquals(-0.125D, vehicle.motion.y, 1.0E-9D);
        assertEquals(0.5D, vehicle.motion.z, 1.0E-9D);
    }

    @Test
    void subLevelMarkerIsRecognisedAndUnbreakable() {
        final Object marker = MtsVehicleReflection.newPoint(0.0D, MtsSubLevelBlockCollision.MARKER_Y, 0.0D);
        assertNotNull(marker);
        assertTrue(MtsSubLevelBlockCollision.isMarker(marker));
        assertEquals(Float.MAX_VALUE, MtsSubLevelBlockCollision.markerHardness(marker), 0.0D);

        final Object realBlock = MtsVehicleReflection.newPoint(4.0D, 70.0D, -2.0D);
        assertNotNull(realBlock);
        assertFalse(MtsSubLevelBlockCollision.isMarker(realBlock));
        assertTrue(Double.isNaN(MtsSubLevelBlockCollision.markerHardness(realBlock)));
    }
}
