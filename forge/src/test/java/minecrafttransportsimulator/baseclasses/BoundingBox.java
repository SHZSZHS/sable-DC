package minecrafttransportsimulator.baseclasses;

/**
 * Test-only stand-in for MTS's world-space collision box. Mirrors the public
 * centre/radius layout read by {@code MtsVehicleReflection}.
 */
public class BoundingBox {

    /** Real JSON collision boxes have a definition; part-slot boxes do not. */
    public final Object definition;

    public final Point3D globalCenter;

    public double widthRadius;
    public double heightRadius;
    public double depthRadius;

    public BoundingBox(final double x, final double y, final double z,
                       final double widthRadius, final double heightRadius, final double depthRadius) {
        this(new Object(), x, y, z, widthRadius, heightRadius, depthRadius);
    }

    public BoundingBox(final Object definition, final double x, final double y, final double z,
                       final double widthRadius, final double heightRadius, final double depthRadius) {
        this.definition = definition;
        this.globalCenter = new Point3D(x, y, z);
        this.widthRadius = widthRadius;
        this.heightRadius = heightRadius;
        this.depthRadius = depthRadius;
    }
}
