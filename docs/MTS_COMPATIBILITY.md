# Immersive Vehicles (MTS) collision compatibility

Sable ships an optional collision bridge for Immersive Vehicles. It is compiled
into the normal Forge JAR, but it does nothing unless the `mts` mod is present:

- Without `mts`, no listener is registered and no MTS class is touched.
- With `mts`, Sable logs `Immersive Vehicles detected; MTS vehicles now collide
  with Sable sub-levels using their real collision boxes`.

The bridge has **no compile-time dependency on MTS**. Every MTS member is read
through reflection; a missing field or method degrades to "no vehicle
collision" instead of crashing.

## Why it is needed

MTS simulates vehicles with its own physics and only exposes a very small
Minecraft builder hitbox (0.05-0.5 blocks). The real vehicle shape lives in a
multipart collision composite:

| Member | Meaning |
| --- | --- |
| `mcinterface1201.BuilderEntityExisting#entity` | internal MTS vehicle entity |
| `mcinterface1201.BuilderEntityExisting#collisionBoxes` | `WrapperAABBCollective` |
| `WrapperAABBCollective#getBoxes()` | real entity-collision `BoundingBox`es |
| `BoundingBox#globalCenter`, `widthRadius`, `heightRadius`, `depthRadius` | world-space box |
| `AEntityVehicleC_Colliding#currentMass` | vehicle mass in kg |

These members were verified against the installed
`Immersive Vehicles-1.20.1-24.0.0.jar` with `javap`.

## What the bridge does

### 1. Mirrors the real vehicle shape into Sable physics

For every vehicle near a sub-level (within 24 blocks of its bounds) the bridge
reads the real collision boxes, splits the vehicle mass across them, and adds a
dynamic `BoxPhysicsObject` per box to the Rapier scene. Before every physics
substep it teleports each body to the current vehicle box centre, replaces the
engine-side velocity with the vehicle's tick velocity, and removes accumulated
gravity/solver velocity. Sub-levels therefore collide with the true vehicle
shape, and the vehicle can push or support sub-levels.

At most 12 vehicles are mirrored per level, and at most 32 boxes per vehicle
(interaction-only boxes thinner than 1/16 block are skipped).

### 2. Extends MTS's own collision queries with sub-level blocks

A `@Pseudo` mixin on `mcinterface1201.WrapperWorld` appends sub-level block
bounds to `updateBoundingBoxCollisions` using MTS's own per-axis depth rules.
`getBlockHardness` reports the synthetic marker position as unbreakable, so MTS
stops the vehicle instead of trying to mine the sub-level. This makes MTS
vehicles drive onto, rest on, and crash into Sable structures through MTS's
normal motion, crash-damage and client-synchronisation code.

Two additional pieces keep the interaction stable:

- **Body colliders for entity-only packs.** Packs such as the official V29 pack
  only define entity collision groups, so their vehicles have no body-vs-block
  collision at all and every wheel treats a sub-level wall as a climbable step.
  When a vehicle has no block-collision boxes, the bridge promotes its largest
  real body boxes to `CollisionType.BLOCK` at runtime (up to eight boxes). MTS's
  own `correctCollidingMovement` then stops the chassis at walls instead of
  relying on the wheels. The promotion is also performed on the client so
  prediction matches the server.
- **Climb-probe awareness.** MTS probes for a free step-up position with
  `checkForCollisions`. That probe is now sub-level aware, so a tall sub-level
  wall stays blocked for every probe offset and the wheel is added to MTS's
  block colliders instead of lifting the vehicle up the wall.
- **Swept, relative-motion collision.** Block bounds are swept by the contacted
  sub-level's own per-tick displacement and depths are computed against the
  vehicle's motion *relative* to that sub-level. A platform moving faster than
  one block per tick therefore carries the vehicle instead of passing through
  it. Implausible velocities (teleport/solver spikes above 40 m/s) are ignored.

### 3. Contact velocity transfer

Position corrections proved unstable: the vehicle kept re-penetrating and
bouncing. The bridge therefore transfers **velocity**, never position:

- For every vehicle body/wheel box touching a sub-level block, the block's
  material-point displacement over the last tick is converted to a velocity and
  only its component along the contact normal is taken, and only when the block
  is moving into the vehicle.
- The target normal velocity is stored for the vehicle and applied by a mixin at
  the head of MTS's own `moveVehicle`, after MTS has computed forces, brakes and
  suspension but immediately before it integrates motion into position. MTS
  therefore cannot cancel the transfer, and no position is ever teleported.
- Existing velocity along the normal is preserved when it already moves with
  (or faster than) the structure. Tangential velocity is not modified, so a
  sideways wall hit cannot spin the wheels up along the forward axis.
- Contact normals are classified from the **unswept** block bounds using the
  smallest absolute overlap. Sweeping is only used to detect a fast-moving block,
  so a rising floor is never mistaken for a side wall (or vice versa).
- The material-point velocity uses the sub-level pose change of the last tick.
  Solver jitter (large instantaneous velocity, tiny displacement) is ignored.

This makes a rising floor set the vehicle's vertical velocity to the floor's
velocity, so the relative normal motion is zero and the collision depth stays
zero: no repeated penetration, no bounce. A moving wall does the same
horizontally. A stationary structure transfers nothing and MTS handles the
elastic collision normally.

## Verification

Tested in the `Aeronautics-1.20.1-Forge_47.4.10` instance with
Immersive Vehicles 24.0.0 and the official pack V29:

```
Mirroring 3 MTS collision boxes (0 block-collision boxes, 350 kg total) into Sable's physics scene
MTS vehicle collision queries now include Sable sub-level blocks
```

The first line proves the real multipart shape is in Rapier; the second proves
the MTS-side collision query saw a Sable sub-level. A Quad was summoned above a
`/sable spawn platform` sub-level and both directions stayed stable while the
scene was saved and reloaded.

## Limitations

- MTS remains authoritative over its own simulation. Sable mirrors geometry; it
  does not replace MTS integration or engine code.
- Vehicles whose packs define no `block` collision group (the official V29 pack
  uses entity-only boxes for its Quad) get up to eight promoted body colliders.
  Packs with explicit `block` groups are left untouched.
- A one-block-high platform edge can still be climbed: that is MTS's intended
  step-up behaviour and is also required to drive onto sub-level decks. Tall
  walls are blocked by the body colliders and the climb-probe fix.
- Contact transfer does not rotate the vehicle model with a rotating deck. The
  material-point velocity still carries the vehicle around the pivot.
- Transfer only targets the contact normal velocity, capped at 40 m/s. A
  structure moving faster than that can outrun the velocity transfer; swept
  collision remains the fallback.
- Sub-level block shapes are injected as their world-axis-aligned bounds. This
  matches MTS's own AABB collision model but is an approximation for strongly
  rotated sub-levels.
- If a future MTS version changes one of the reflected members, the affected
  direction silently disables itself and a warning is written to the log.

## Tuning

The active stability constants live at the top of the bridge classes:

| Constant | Value | Effect |
| --- | --- | --- |
| `MARGIN` (`MtsContactVelocity`) | 0.15 | contact tolerance around a vehicle box |
| `MAX_SUB_STEP` | 1.5 | largest sub-level pose change considered for a sweep |
| `MIN_BLOCK_VELOCITY` | 0.02 | below this (m/s) no normal velocity is transferred |
| `MAX_VELOCITY` | 40 | transferred normal velocity cap (m/s) |
| `MAX_SWEEP` (`MtsSubLevelBlockCollision`) | 1.0 | maximum collision sweep per tick (blocks) |
| `MAX_DEPTH` | 0.5 | per-call collision depth cap (blocks) |
| `MAX_MIRRORED_VELOCITY` | 30 | mirrored body velocity cap (m/s) |

Raising `MAX_VELOCITY` lets faster structures carry vehicles; lowering it makes
the transfer more conservative. The velocity is applied through the
`moveVehicle` mixin, so it is not damped by MTS's force pass.
