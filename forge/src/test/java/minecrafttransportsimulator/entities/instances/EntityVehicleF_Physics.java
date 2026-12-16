package minecrafttransportsimulator.entities.instances;

import minecrafttransportsimulator.baseclasses.Point3D;

/**
 * Test-only stand-in for MTS's drivable vehicle entity. Mirrors the public
 * fields used by {@code MtsVehicleReflection}.
 */
public class EntityVehicleF_Physics {

    public final Point3D motion = new Point3D();
    public final double speedFactor = 1.0D;
    public double currentMass = 600.0D;
}
