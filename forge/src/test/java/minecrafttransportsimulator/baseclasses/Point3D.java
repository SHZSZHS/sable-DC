package minecrafttransportsimulator.baseclasses;

/**
 * Test-only stand-in for MTS's mutable point type. Mirrors the public field
 * layout used by {@code MtsVehicleReflection}.
 */
public class Point3D {

    public double x;
    public double y;
    public double z;

    public Point3D() {
        this(0.0D, 0.0D, 0.0D);
    }

    public Point3D(final double x, final double y, final double z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }
}
