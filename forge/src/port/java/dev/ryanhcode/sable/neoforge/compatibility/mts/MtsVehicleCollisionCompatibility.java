package dev.ryanhcode.sable.neoforge.compatibility.mts;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.physics.PhysicsPipelineBody;
import dev.ryanhcode.sable.api.physics.object.box.BoxPhysicsObject;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.forge.event.ForgeSablePrePhysicsTickEvent;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.fml.ModList;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Optional Immersive Vehicles (MTS) collision bridge.
 *
 * <p>MTS drives its vehicles with a bespoke physics simulation and only exposes
 * a tiny builder entity hitbox to Minecraft. Sable's Rapier scene, on the other
 * hand, only knows about sub-levels and their blocks. The two therefore used to
 * pass straight through each other.</p>
 *
 * <p>This bridge mirrors every vehicle's <strong>real</strong> multi-part
 * collision boxes (read from {@code WrapperAABBCollective#getBoxes()}) into
 * Sable's physics scene as dynamic boxes whose pose and velocity are re-applied
 * before each physics substep. Sub-levels then collide with the true vehicle
 * shape instead of a 0.5 block cube. A contact correction is fed back into MTS's
 * own motion so a moving sub-level can also shove a parked vehicle.</p>
 *
 * <p>Nothing here links against MTS at compile time. The bridge is registered
 * only when the {@code mts} mod is present, and every failure is contained.</p>
 */
public final class MtsVehicleCollisionCompatibility {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final String MTS_MOD_ID = "mts";

    /** How far outside a sub-level's bounds vehicles are still mirrored. */
    private static final double TRACKING_MARGIN = 24.0D;

    /** Safety cap on simultaneously mirrored vehicles per level. */
    private static final int MAX_VEHICLES_PER_LEVEL = 12;

    /** Synthetic body mass fallback when MTS has not computed a mass yet. */
    private static final double FALLBACK_DENSITY = 300.0D;

    /** Bounds applied to a single mirrored body's mass. */
    private static final double MIN_BOX_MASS = 2.0D;
    private static final double MAX_BOX_MASS = 2000.0D;

    /** A vehicle that jumps more than this in one tick is treated as teleported. */
    private static final double MAX_TRUSTED_TICK_MOTION = 4.0D;

    /** Relative strength of the contact correction fed back into MTS motion. */
    private static final double CONTACT_FEEDBACK_STRENGTH = 0.08D;

    /** Maximum world-space correction applied to a vehicle per tick. */
    private static final double MAX_CONTACT_CORRECTION = 0.10D;

    /** Corrections smaller than this are noise and are discarded. */
    private static final double CONTACT_DEAD_ZONE = 0.02D;

    /** Fraction of the relative velocity converted to friction per tick. */
    private static final double FRICTION_MOVING = 0.30D;
    private static final double FRICTION_RESTING = 0.04D;
    private static final double MAX_FRICTION_STEP = 0.12D;
    private static final double TICK_SECONDS = 1.0D / 20.0D;

    /** Upper bound on mirrored body velocity, to avoid solver spikes. */
    private static final double MAX_MIRRORED_VELOCITY = 30.0D;

    private static final Quaterniond IDENTITY = new Quaterniond();

    private static final Map<Level, LevelState> LEVELS = new WeakHashMap<>();

    private static boolean registered;
    private static boolean enabled;
    private static boolean failureReported;

    private static final java.util.concurrent.atomic.AtomicInteger MIRROR_LOG_COUNT =
            new java.util.concurrent.atomic.AtomicInteger();

    private MtsVehicleCollisionCompatibility() {
    }

    /**
     * Registers the optional bridge. Safe to call more than once.
     */
    public static void register() {
        if (registered) {
            return;
        }
        registered = true;

        if (!isMtsLoaded()) {
            LOGGER.info("Immersive Vehicles is not installed; vehicle collision compatibility is inactive");
            return;
        }

        try {
            MinecraftForge.EVENT_BUS.addListener(MtsVehicleCollisionCompatibility::onLevelTick);
            MinecraftForge.EVENT_BUS.addListener(MtsVehicleCollisionCompatibility::onPrePhysicsTick);
            MinecraftForge.EVENT_BUS.addListener(MtsVehicleCollisionCompatibility::onLevelUnload);
            enabled = true;
            LOGGER.info("Immersive Vehicles detected; MTS vehicles now collide with Sable sub-levels using their real collision boxes");
        } catch (final Throwable throwable) {
            LOGGER.error("Failed to register Immersive Vehicles collision compatibility", throwable);
        }
    }

    private static boolean isMtsLoaded() {
        try {
            final ModList modList = ModList.get();
            return modList != null && modList.isLoaded(MTS_MOD_ID);
        } catch (final Throwable throwable) {
            LOGGER.debug("Could not query the mod list for Immersive Vehicles", throwable);
            return false;
        }
    }

    private static void onLevelTick(final TickEvent.LevelTickEvent event) {
        if (!enabled || event.phase != TickEvent.Phase.END) {
            return;
        }

        if (event.level.isClientSide()) {
            // The client runs the same MTS collision code. Promote body boxes
            // there as well so client prediction stops the body at sub-level
            // walls instead of diverging from the server.
            if (event.level.getGameTime() % 20L == 0L) {
                try {
                    promoteClientVehicleBoxes(event.level);
                } catch (final Throwable throwable) {
                    LOGGER.debug("Could not promote client-side MTS vehicle body boxes", throwable);
                }
            }
            return;
        }

        if (!(event.level instanceof final ServerLevel level)) {
            return;
        }

        try {
            tickLevel(level);
        } catch (final Throwable throwable) {
            reportFailure(throwable);
        }
    }

    private static void promoteClientVehicleBoxes(final Level level) {
        if (level.players().isEmpty()) {
            return;
        }

        // Keep the entity query bounded. Sable refuses abnormally large AABBs.
        final net.minecraft.world.entity.player.Player player = level.players().get(0);
        final net.minecraft.world.phys.AABB bounds = player.getBoundingBox().inflate(64.0D);

        for (final Entity entity : level.getEntities((Entity) null, bounds, ignored -> true)) {
            if (MtsVehicleReflection.isVehicleBuilder(entity)) {
                MtsVehicleReflection.snapshot(entity);
            }
        }
    }

    private static void tickLevel(final ServerLevel level) {
        final SubLevelContainer container = SubLevelContainer.getContainer(level);
        final SubLevelPhysicsSystem system = SubLevelPhysicsSystem.get(level);

        if (container == null || system == null) {
            removeLevel(level);
            return;
        }

        final List<? extends SubLevel> subLevels = container.getAllSubLevels();
        if (subLevels.isEmpty()) {
            removeLevel(level);
            return;
        }

        final LevelState state = LEVELS.computeIfAbsent(level, ignored -> new LevelState());

        final List<BoundingBox3d> ranges = new ArrayList<>(subLevels.size());
        final List<BoundingBox3d> contactRanges = new ArrayList<>(subLevels.size());
        for (final SubLevel subLevel : subLevels) {
            if (subLevel.isRemoved()) {
                continue;
            }
            final BoundingBox3d bounds = new BoundingBox3d(subLevel.boundingBox());
            final BoundingBox3d contactBounds = new BoundingBox3d(bounds);
            contactBounds.expand(1.0D);
            bounds.expand(TRACKING_MARGIN);
            ranges.add(bounds);
            contactRanges.add(contactBounds);
        }

        if (ranges.isEmpty()) {
            removeLevel(level);
            return;
        }

        // Drop vehicles that are gone, or that are no longer anywhere near a sub-level.
        state.vehicles.entrySet().removeIf(entry -> {
            final Entity entity = entry.getKey();
            final boolean stale = entity.isRemoved()
                    || entity.level() != level
                    || !isNearAny(entity.getX(), entity.getY(), entity.getZ(), ranges);

            if (stale) {
                entry.getValue().destroy();
            }
            return stale;
        });

        for (final Entity entity : level.getEntities().getAll()) {
            if (!MtsVehicleReflection.isVehicleBuilder(entity)) {
                continue;
            }
            if (!isNearAny(entity.getX(), entity.getY(), entity.getZ(), ranges)) {
                continue;
            }

            VehicleState vehicle = state.vehicles.get(entity);
            if (vehicle == null) {
                if (state.vehicles.size() >= MAX_VEHICLES_PER_LEVEL) {
                    continue;
                }
                vehicle = new VehicleState(entity);
                state.vehicles.put(entity, vehicle);
            }

            vehicle.refresh(system);
            vehicle.updateContactVelocity(level);
            // Contact feedback is only trusted while the vehicle really is next
            // to a sub-level. Otherwise a body clipping vanilla terrain would be
            // mistaken for a sub-level push and make the vehicle hop.
            vehicle.contactFeedbackEnabled = isNearAny(
                    entity.getX(), entity.getY(), entity.getZ(), contactRanges);
        }
    }

    private static boolean isNearAny(final double x, final double y, final double z, final List<BoundingBox3d> ranges) {
        for (final BoundingBox3d range : ranges) {
            if (x >= range.minX && x <= range.maxX
                    && y >= range.minY && y <= range.maxY
                    && z >= range.minZ && z <= range.maxZ) {
                return true;
            }
        }
        return false;
    }

    private static void onPrePhysicsTick(final ForgeSablePrePhysicsTickEvent event) {
        if (!enabled) {
            return;
        }

        final SubLevelPhysicsSystem system = event.getPhysicsSystem();
        final LevelState state = LEVELS.get(system.getLevel());
        if (state == null) {
            return;
        }

        final PhysicsPipeline pipeline = system.getPipeline();

        try {
            for (final VehicleState vehicle : state.vehicles.values()) {
                vehicle.applyToPipeline(pipeline);
            }
        } catch (final Throwable throwable) {
            reportFailure(throwable);
        }
    }

    private static void onLevelUnload(final LevelEvent.Unload event) {
        if (event.getLevel() instanceof final Level level) {
            removeLevel(level);
        }
    }

    private static void removeLevel(final Level level) {
        final LevelState state = LEVELS.remove(level);
        if (state != null) {
            state.clear();
        }
    }

    private static void reportFailure(final Throwable throwable) {
        if (failureReported) {
            LOGGER.debug("Immersive Vehicles collision compatibility failed again", throwable);
            return;
        }

        failureReported = true;
        LOGGER.error("Immersive Vehicles collision compatibility failed and will be disabled", throwable);
        enabled = false;
        for (final LevelState state : LEVELS.values()) {
            state.clear();
        }
        LEVELS.clear();
    }

    private static final class LevelState {
        private final Map<Entity, VehicleState> vehicles = new IdentityHashMap<>();

        private LevelState() {
        }

        private void clear() {
            for (final VehicleState vehicle : this.vehicles.values()) {
                vehicle.destroy();
            }
            this.vehicles.clear();
        }
    }

    private static final class VehicleState {
        private final Entity builder;

        private final List<BoxPhysicsObject> bodies = new ArrayList<>();
        private final List<Vector3d> targets = new ArrayList<>();
        private final List<Vector3d> velocities = new ArrayList<>();

        private long shapeSignature;
        private boolean active;
        private boolean contactFeedbackEnabled;
        private long lastContactTick = Long.MIN_VALUE;

        private List<MtsVehicleReflection.VehicleBox> bodyBoxes = List.of();
        private List<MtsVehicleReflection.VehicleBox> wheelBoxes = List.of();

        private VehicleState(final Entity builder) {
            this.builder = builder;
        }

        private void refresh(final SubLevelPhysicsSystem system) {
            final MtsVehicleReflection.VehicleSnapshot snapshot = MtsVehicleReflection.snapshot(this.builder);

            if (snapshot == null || snapshot.boxes().isEmpty()) {
                this.destroy();
                return;
            }

            this.bodyBoxes = snapshot.boxes();
            this.wheelBoxes = MtsVehicleReflection.wheelBoxes(this.builder);

            final long signature = shapeSignature(snapshot);
            if (!this.active || signature != this.shapeSignature) {
                this.rebuild(system, snapshot, signature);
                return;
            }

            this.advanceTargets(snapshot);
        }

        /**
         * Computes the target normal velocity for moving sub-level contacts and
         * hands it to the {@code moveVehicle} mixin. No position or motion is
         * written here; the mixin applies the velocity just before integration.
         */
        private void updateContactVelocity(final ServerLevel level) {
            final Object internal = MtsVehicleReflection.getValue(this.builder, "entity");
            if (internal == null) {
                return;
            }

            final Vector3d velocity = MtsContactVelocity.compute(
                    level, this.bodyBoxes, this.wheelBoxes, new Vector3d());

            MtsContactVelocity.submit(internal, velocity);
        }

        private void rebuild(final SubLevelPhysicsSystem system,
                             final MtsVehicleReflection.VehicleSnapshot snapshot,
                             final long signature) {
            this.destroy();

            final List<MtsVehicleReflection.VehicleBox> boxes = snapshot.boxes();
            double totalVolume = 0.0D;
            for (final MtsVehicleReflection.VehicleBox box : boxes) {
                totalVolume += box.volume();
            }

            final double totalMass = snapshot.mass() > 0.0D && Double.isFinite(snapshot.mass())
                    ? snapshot.mass()
                    : Math.max(totalVolume, 0.05D) * FALLBACK_DENSITY;

            final PhysicsPipeline pipeline = system.getPipeline();

            for (final MtsVehicleReflection.VehicleBox box : boxes) {
                final double volumeShare = totalVolume <= 0.0D ? 1.0D / boxes.size() : box.volume() / totalVolume;
                final double mass = clamp(totalMass * volumeShare, MIN_BOX_MASS, MAX_BOX_MASS);

                final Pose3d pose = new Pose3d();
                pose.position().set(box.centerX(), box.centerY(), box.centerZ());

                final BoxPhysicsObject body = new BoxPhysicsObject(
                        pose,
                        new Vector3d(box.halfWidth(), box.halfHeight(), box.halfDepth()),
                        mass);

                try {
                    body.onAddition(system);
                } catch (final Throwable throwable) {
                    LOGGER.debug("Could not add an MTS vehicle collision box to Sable's physics scene", throwable);
                    this.destroy();
                    return;
                }

                if (body.getRuntimeId() == PhysicsPipelineBody.NULL_RUNTIME_ID) {
                    // A non-Rapier (static) pipeline cannot host arbitrary boxes.
                    this.destroy();
                    return;
                }

                this.bodies.add(body);
                this.targets.add(new Vector3d(box.centerX(), box.centerY(), box.centerZ()));
                this.velocities.add(new Vector3d());
            }

            this.shapeSignature = signature;
            this.active = !this.bodies.isEmpty();

            if (this.active && MIRROR_LOG_COUNT.getAndIncrement() < 5) {
                final Object internal = MtsVehicleReflection.getValue(this.builder, "entity");
                final Object blockBoxes = MtsVehicleReflection.getValue(internal, "allBlockCollisionBoxes");
                final int blockBoxCount = blockBoxes instanceof final List<?> list ? list.size() : -1;
                LOGGER.info(
                        "Mirroring {} MTS collision boxes ({} block-collision boxes, {} kg total) into Sable's physics scene",
                        boxes.size(), blockBoxCount, Math.round(totalMass));
            }

            // Force a full first application in the next substep.
            this.applyToPipeline(pipeline);
        }

        private void advanceTargets(final MtsVehicleReflection.VehicleSnapshot snapshot) {
            final List<MtsVehicleReflection.VehicleBox> boxes = snapshot.boxes();

            if (boxes.size() != this.targets.size()) {
                return;
            }

            for (int index = 0; index < boxes.size(); index++) {
                final MtsVehicleReflection.VehicleBox box = boxes.get(index);
                final Vector3d target = this.targets.get(index);
                final Vector3d velocity = this.velocities.get(index);

                final double dx = box.centerX() - target.x;
                final double dy = box.centerY() - target.y;
                final double dz = box.centerZ() - target.z;
                final double distanceSquared = dx * dx + dy * dy + dz * dz;

                if (distanceSquared > MAX_TRUSTED_TICK_MOTION * MAX_TRUSTED_TICK_MOTION) {
                    // Teleport / vehicle respawn: do not turn it into a projectile.
                    velocity.zero();
                } else {
                    // MTS moves its vehicles in blocks per tick; Rapier wants blocks per second.
                    velocity.set(dx * 20.0D, dy * 20.0D, dz * 20.0D);
                    final double speed = velocity.length();
                    if (speed > MAX_MIRRORED_VELOCITY) {
                        velocity.mul(MAX_MIRRORED_VELOCITY / speed);
                    }
                }

                target.set(box.centerX(), box.centerY(), box.centerZ());
            }
        }

        private void applyToPipeline(final PhysicsPipeline pipeline) {
            if (!this.active) {
                return;
            }

            for (int index = 0; index < this.bodies.size(); index++) {
                final BoxPhysicsObject body = this.bodies.get(index);
                if (!body.isActive() || body.getRuntimeId() == PhysicsPipelineBody.NULL_RUNTIME_ID) {
                    continue;
                }

                final Vector3d target = this.targets.get(index);
                final Vector3d velocity = this.velocities.get(index);

                pipeline.teleport(body, target, IDENTITY);

                // Replace, rather than add to, the engine-side velocity. Keeping the
                // solver/gravity accumulation would slowly pump energy into contacts.
                final Vector3d currentLinear = pipeline.getLinearVelocity(body, new Vector3d());
                final Vector3d currentAngular = pipeline.getAngularVelocity(body, new Vector3d());
                pipeline.addLinearAndAngularVelocity(
                        body,
                        new Vector3d(velocity).sub(currentLinear),
                        currentAngular.negate());
            }
        }

        /**
         * Pulls the vehicle's horizontal velocity towards the supporting
         * sub-level's contact-point velocity. MTS has no concept of a moving
         * block, so without this a moving deck slides under a parked vehicle and
         * the wheels fight the motion (jitter).
         */
        private void applySubLevelFriction(final ServerLevel level) {
            if (!this.active || !this.contactFeedbackEnabled || this.targets.isEmpty()) {
                return;
            }

            // Unmanned vehicles are handled by attachment, never by contact
            // impulses. If attachment is not possible they simply stay free.
            if (MtsVehicleReflection.isUnmanned(this.builder)) {
                return;
            }

            // Friction is a contact response, not a proximity effect: only apply
            // it while the solver has actually pushed a mirrored body recently.
            if (level.getGameTime() - this.lastContactTick > 2L) {
                return;
            }

            double minX = Double.MAX_VALUE;
            double minY = Double.MAX_VALUE;
            double minZ = Double.MAX_VALUE;
            double maxX = -Double.MAX_VALUE;
            double maxY = -Double.MAX_VALUE;
            double maxZ = -Double.MAX_VALUE;

            for (final Vector3d target : this.targets) {
                minX = Math.min(minX, target.x);
                minY = Math.min(minY, target.y);
                minZ = Math.min(minZ, target.z);
                maxX = Math.max(maxX, target.x);
                maxY = Math.max(maxY, target.y);
                maxZ = Math.max(maxZ, target.z);
            }

            final BoundingBox3d query = new BoundingBox3d(
                    minX - 0.75D, minY - 0.75D, minZ - 0.75D,
                    maxX + 0.75D, maxY + 0.75D, maxZ + 0.75D);

            final Vector3d center = new Vector3d(
                    (minX + maxX) * 0.5D, (minY + maxY) * 0.5D, (minZ + maxZ) * 0.5D);

            SubLevel supporting = null;
            Vector3d velocity = null;
            double bestSpeed = -1.0D;

            for (final SubLevel candidate : Sable.HELPER.getAllIntersecting(level, query)) {
                if (candidate.isRemoved()) {
                    continue;
                }

                // Pose delta, not instantaneous velocity: a shaking structure
                // has large velocity spikes with almost no displacement.
                final Vector3d delta = new Vector3d(candidate.logicalPose().position())
                        .sub(candidate.lastPose().position());
                delta.set(
                        clamp(delta.x, -1.0D, 1.0D),
                        clamp(delta.y, -1.0D, 1.0D),
                        clamp(delta.z, -1.0D, 1.0D));

                final double speed = delta.lengthSquared();
                if (speed > bestSpeed) {
                    bestSpeed = speed;
                    supporting = candidate;
                    velocity = new Vector3d(delta).mul(20.0D);
                }
            }

            if (supporting == null || velocity == null) {
                return;
            }

            if (!Double.isFinite(velocity.x) || !Double.isFinite(velocity.y) || !Double.isFinite(velocity.z)) {
                return;
            }

            final Object internal = MtsVehicleReflection.getValue(this.builder, "entity");
            final Object motionObject = MtsVehicleReflection.getValue(internal, "motion");
            final double[] motion = MtsVehicleReflection.readPoint(motionObject);
            final double speedFactor = MtsVehicleReflection.getDouble(internal, "speedFactor");

            if (motion == null || !Double.isFinite(speedFactor) || speedFactor < 1.0E-4D) {
                return;
            }

            final boolean subLevelMoving = velocity.lengthSquared() > 0.0025D;
            final double coefficient = subLevelMoving ? FRICTION_MOVING : FRICTION_RESTING;

            final double subDeltaX = velocity.x * TICK_SECONDS;
            final double subDeltaZ = velocity.z * TICK_SECONDS;

            final double actualX = motion[0] * speedFactor;
            final double actualZ = motion[2] * speedFactor;

            final double deltaX = clamp((subDeltaX - actualX) * coefficient, -MAX_FRICTION_STEP, MAX_FRICTION_STEP);
            // Vertical support is handled by the swept relative-motion collision
            // depth. Adding vertical friction as well makes suspensions bounce.
            final double deltaZ = clamp((subDeltaZ - actualZ) * coefficient, -MAX_FRICTION_STEP, MAX_FRICTION_STEP);

            if (deltaX == 0.0D && deltaZ == 0.0D) {
                return;
            }

            MtsVehicleReflection.writePoint(motionObject,
                    motion[0] + deltaX / speedFactor,
                    motion[1],
                    motion[2] + deltaZ / speedFactor);
        }

        private void applyContactFeedback(final double timeStep) {
            if (!this.active || this.bodies.isEmpty() || !this.contactFeedbackEnabled) {
                return;
            }

            // Unmanned vehicles are kinematic while attached and must never be
            // pushed by solver feedback. Manned vehicles keep elastic feedback.
            if (MtsVehicleReflection.isUnmanned(this.builder)) {
                return;
            }

            double correctionX = 0.0D;
            double correctionY = 0.0D;
            double correctionZ = 0.0D;
            int samples = 0;

            for (int index = 0; index < this.bodies.size(); index++) {
                final BoxPhysicsObject body = this.bodies.get(index);
                if (!body.isActive() || body.getRuntimeId() == PhysicsPipelineBody.NULL_RUNTIME_ID) {
                    continue;
                }

                body.updatePose();
                final Vector3dc pose = body.getPose().position();
                final Vector3d target = this.targets.get(index);
                final Vector3d velocity = this.velocities.get(index);

                // The body is teleported to the target each substep; over one step it
                // should only travel target-relative with its own velocity. Anything
                // beyond that is the solver pushing the vehicle out of a sub-level.
                final double expectedX = velocity.x * timeStep;
                final double expectedY = velocity.y * timeStep;
                final double expectedZ = velocity.z * timeStep;

                final double dx = pose.x() - target.x - expectedX;
                final double dy = pose.y() - target.y - expectedY;
                final double dz = pose.z() - target.z - expectedZ;

                if (dx * dx + dy * dy + dz * dz < 1.0E-8D) {
                    continue;
                }

                correctionX += dx;
                correctionY += dy;
                correctionZ += dz;
                samples++;
            }

            if (samples == 0) {
                return;
            }

            correctionX /= samples;
            correctionY /= samples;
            correctionZ /= samples;

            final double length = Math.sqrt(correctionX * correctionX + correctionY * correctionY + correctionZ * correctionZ);
            if (!Double.isFinite(length) || length < CONTACT_DEAD_ZONE) {
                return;
            }

            if (length > MAX_CONTACT_CORRECTION) {
                final double scale = MAX_CONTACT_CORRECTION / length;
                correctionX *= scale;
                correctionY *= scale;
                correctionZ *= scale;
            }

            this.lastContactTick = this.builder.level().getGameTime();

            MtsVehicleReflection.addVehicleMotion(
                    this.builder,
                    correctionX * CONTACT_FEEDBACK_STRENGTH,
                    correctionY * CONTACT_FEEDBACK_STRENGTH,
                    correctionZ * CONTACT_FEEDBACK_STRENGTH);
        }

        private void destroy() {
            MtsContactVelocity.remove(MtsVehicleReflection.getValue(this.builder, "entity"));

            for (final BoxPhysicsObject body : this.bodies) {
                if (body.isActive() && body.getRuntimeId() != PhysicsPipelineBody.NULL_RUNTIME_ID) {
                    try {
                        body.onRemoved();
                    } catch (final Throwable throwable) {
                        LOGGER.debug("Could not remove an MTS vehicle collision box from Sable's physics scene", throwable);
                    }
                }
            }

            this.bodies.clear();
            this.targets.clear();
            this.velocities.clear();
            this.active = false;
            this.shapeSignature = 0L;
        }

        private static long shapeSignature(final MtsVehicleReflection.VehicleSnapshot snapshot) {
            long signature = snapshot.boxes().size() * 31L;
            for (final MtsVehicleReflection.VehicleBox box : snapshot.boxes()) {
                signature = signature * 31L + Math.round(box.halfWidth() * 1024.0D);
                signature = signature * 31L + Math.round(box.halfHeight() * 1024.0D);
                signature = signature * 31L + Math.round(box.halfDepth() * 1024.0D);
            }
            signature = signature * 31L + Math.round(Math.max(snapshot.mass(), 0.0D));
            return signature;
        }
    }

    private static double clamp(final double value, final double min, final double max) {
        return Math.max(min, Math.min(max, value));
    }
}



