package mcinterface1201;

/**
 * Test-only stand-in for MTS's builder entity. Mirrors the field layout used by
 * {@code MtsVehicleReflection} (protected {@code entity}, public
 * {@code collisionBoxes}).
 */
public class BuilderEntityExisting {

    protected Object entity;
    public Object collisionBoxes;

    public BuilderEntityExisting() {
    }

    public BuilderEntityExisting(final Object entity, final Object collisionBoxes) {
        this.entity = entity;
        this.collisionBoxes = collisionBoxes;
    }
}
