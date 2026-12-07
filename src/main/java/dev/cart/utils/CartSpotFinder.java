package dev.cart.utils;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Finds places where a rail and a TNT minecart can actually go.
 *
 * <p>A valid cart spot needs air, a clearable plant or another replaceable block in the cell, a sturdy block
 * below it for the rail to sit on, no entity standing in it, to be within reach and outside the self safety
 * radius, and to be visible from the eyes so the arrow can fly there.
 */
public final class CartSpotFinder {
    private static final int SEARCH_RADIUS = 2;

    /** How many visible spots are checked against the arrow's arc. */
    private static final int MAX_ARC_CHECKS = 3;

    private CartSpotFinder() {
    }

    /** Uses the block the player is looking at as the support block for the rail. */
    public static CartSpot fromCrosshair(double placeRange, double selfDistance) {
        if (mc.level == null || mc.player == null) return null;
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return null;

        BlockPos clicked = hit.getBlockPos();
        BlockState clickedState = mc.level.getBlockState(clicked);

        // Aiming at grass and friends: the rail goes into that cell, which is broken first. The other half
        // of a tall plant is tried too, since only one half can hold the rail.
        if (clickedState.canBeReplaced() || CartClear.isClearable(clicked)) {
            if (isValid(clicked, placeRange, selfDistance)) return new CartSpot(clicked);

            BlockPos below = clicked.below();
            BlockState belowState = mc.level.getBlockState(below);
            if ((belowState.canBeReplaced() || CartClear.isClearable(below)) && isValid(below, placeRange, selfDistance)) {
                return new CartSpot(below);
            }
        }

        // Otherwise the rail goes on top of the block that was clicked.
        if (isValid(clicked.above(), placeRange, selfDistance)) return new CartSpot(clicked.above());
        return null;
    }

    /** Finds the spot closest to the target that is also reachable and visible. */
    public static CartSpot nearEntity(Entity target, double cartDistance, double placeRange, double selfDistance, double speed) {
        if (mc.level == null || mc.player == null) return null;

        BlockPos feet = BlockPos.containing(target.getX(), target.getY(), target.getZ());
        Vec3 targetCenter = new Vec3(target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ());
        Vec3 eye = mc.player.getEyePosition();

        // One entity query for the whole search. The checks below used to ask the level again for every
        // candidate cell, which is the expensive part of picking a spot.
        List<Entity> nearby = mc.level.getEntities((Entity) null, new AABB(eye, targetCenter).inflate(cartDistance + SEARCH_RADIUS + 2.0));

        List<Candidate> candidates = new ArrayList<>();

        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -SEARCH_RADIUS; dx <= SEARCH_RADIUS; dx++) {
                for (int dz = -SEARCH_RADIUS; dz <= SEARCH_RADIUS; dz++) {
                    BlockPos railPos = feet.offset(dx, dy, dz);
                    CartSpot candidate = new CartSpot(railPos);

                    // The cheapest rejection first: a cell too far from the target is never the spot.
                    Vec3 center = candidate.aimPoint();
                    double enemyDistance = center.distanceTo(targetCenter);
                    if (enemyDistance > cartDistance) continue;

                    if (!isPlaceable(railPos, placeRange, selfDistance, nearby)) continue;

                    // Prefer a cart whose arrow line does not pass through a player or mob, then the one
                    // closest to the target, then the one closest to us.
                    double score = (hasClearShot(eye, candidate, nearby) ? 0 : 100) + enemyDistance + center.distanceTo(eye) * 0.1;
                    candidates.add(new Candidate(candidate, score));
                }
            }
        }

        candidates.sort(Comparator.comparingDouble(Candidate::score));

        // The sight ray is the expensive check. The rays stop as soon as the best three visible spots are
        // known, which is the same set the unbounded search lead to its arc check, so a normal pick costs
        // three clips instead of one per cell.
        List<Candidate> visible = new ArrayList<>();

        for (Candidate candidate : candidates) {
            if (visible.size() >= MAX_ARC_CHECKS) break;
            if (hasLineOfSight(eye, candidate.spot())) visible.add(candidate);
        }

        if (visible.isEmpty()) return null;

        // A clear straight line says little about the arc the arrow actually flies, so the closest few
        // spots are checked against the trajectory before one is picked.
        for (Candidate candidate : visible) {
            CartSpot spot = candidate.spot();
            if (hasClearPath(eye, spot, speed, Vec3.ZERO, nearby)) return spot;
        }

        return visible.get(0).spot();
    }

    private record Candidate(CartSpot spot, double score) {
    }

    /** Whether a rail and the minecart on it can be placed in this cell. */
    public static boolean isValid(BlockPos railPos, double placeRange, double selfDistance) {
        return isValid(railPos, placeRange, selfDistance, null);
    }

    /**
     * @param nearby entities the caller already fetched, or null to ask the level
     */
    private static boolean isValid(BlockPos railPos, double placeRange, double selfDistance, List<Entity> nearby) {
        if (mc.level == null || mc.player == null) return false;
        if (!isPlaceable(railPos, placeRange, selfDistance, nearby)) return false;

        // The ray is the most expensive check, so it goes last.
        return hasLineOfSight(mc.player.getEyePosition(), new CartSpot(railPos));
    }

    /** Everything a valid spot needs except the sight ray. */
    private static boolean isPlaceable(BlockPos railPos, double placeRange, double selfDistance, List<Entity> nearby) {
        if (mc.level == null || mc.player == null) return false;

        Vec3 eye = mc.player.getEyePosition();

        // The cheap arithmetic first, so an out-of-range cell costs no block or entity lookups.
        // Vanilla's own acceptance rule for a block interaction: your block reach around the block's box,
        // plus one block of slack, for the rail cell and for the support the rail is clicked on.
        if (!mc.player.isWithinBlockInteractionRange(railPos, 1.0)) return false;
        if (!mc.player.isWithinBlockInteractionRange(railPos.below(), 1.0)) return false;

        // The module's own cap, measured the same way vanilla measures the click.
        if (new AABB(railPos).distanceToSqr(eye) > placeRange * placeRange) return false;
        if (selfDistance > 0 && mc.player.position().distanceTo(Vec3.atCenterOf(railPos)) < selfDistance) return false;

        // Plants are broken before the rail goes down, so a grassy or flowery cell is a valid spot.
        BlockState state = mc.level.getBlockState(railPos);
        if (!state.isAir() && !state.canBeReplaced() && !CartClear.isClearable(railPos)) return false;

        BlockPos supportPos = railPos.below();
        BlockState support = mc.level.getBlockState(supportPos);
        if (!support.isFaceSturdy(mc.level, supportPos, Direction.UP)) return false;
        if (!Blocks.RAIL.defaultBlockState().canSurvive(mc.level, railPos)) return false;

        // No player, mob or minecart standing in the cell.
        if (nearby == null) {
            if (!mc.level.isUnobstructed(Blocks.RAIL.defaultBlockState(), railPos, CollisionContext.empty())) return false;
        } else if (isObstructed(nearby, railPos)) {
            return false;
        }

        return true;
    }

    /** The level's unobstructed test, against an entity list the caller already has. */
    private static boolean isObstructed(List<Entity> nearby, BlockPos railPos) {
        VoxelShape shape = Blocks.RAIL.defaultBlockState().getCollisionShape(mc.level, railPos);
        if (shape.isEmpty()) return false;

        AABB bounds = shape.bounds().move(railPos.getX(), railPos.getY(), railPos.getZ());

        // Like vanilla, only building blocks obstruct a placement: a minecart, a boat or a falling block.
        // A dropped item or an arrow lying in the cell does not count.
        for (Entity entity : nearby) {
            if (entity.isRemoved() || !entity.blocksBuilding) continue;
            if (entity.getBoundingBox().intersects(bounds)) return true;
        }

        return false;
    }

    /**
     * Whether the arrow's own arc, rather than the straight line to the cart, reaches the cart without a
     * block or a mob in the way.
     */
    public static boolean hasClearPath(Vec3 eye, CartSpot spot, double speed, Vec3 motion) {
        return hasClearPath(eye, spot, speed, motion, null);
    }

    private static boolean hasClearPath(Vec3 eye, CartSpot spot, double speed, Vec3 motion, List<Entity> nearby) {
        if (mc.level == null || mc.player == null) return false;

        Vec3 spawn = eye.add(0, -0.1, 0);
        AABB box = spot.cartBox();
        CartAim.Aim aim = CartAim.solve(spawn, box, speed, motion);
        List<CartAim.PathCell> cells = CartAim.pathCells(spawn, box, speed, motion, aim);

        for (CartAim.PathCell cell : cells) {
            if (cell.pos().equals(spot.railPos())) continue;

            BlockState state = mc.level.getBlockState(cell.pos());
            if (!state.isAir() && !state.canBeReplaced() && !CartClear.isClearable(cell.pos())) return false;
        }

        if (nearby == null) nearby = mc.level.getEntities(mc.player, new AABB(eye, spot.aimPoint()).inflate(1.5));

        for (Entity entity : nearby) {
            if (entity == mc.player || !(entity instanceof LivingEntity) || !entity.isAlive() || entity.isSpectator()) continue;

            AABB entityBox = entity.getBoundingBox();

            for (CartAim.PathCell cell : cells) {
                if (entityBox.intersects(new AABB(cell.pos()))) return false;
            }
        }

        return true;
    }

    /**
     * Whether an arrow from the eyes reaches the cart without hitting a player or mob first - an arrow that
     * clips somebody standing in front of the cart never explodes it.
     */
    public static boolean hasClearShot(Vec3 eye, CartSpot spot) {
        return hasClearShot(eye, spot, null);
    }

    private static boolean hasClearShot(Vec3 eye, CartSpot spot, List<Entity> nearby) {
        if (mc.level == null || mc.player == null) return false;

        Vec3 aim = spot.aimPoint();

        if (nearby == null) nearby = mc.level.getEntities(mc.player, new AABB(eye, aim).inflate(0.5));

        for (Entity entity : nearby) {
            if (entity == mc.player || !(entity instanceof LivingEntity) || !entity.isAlive() || entity.isSpectator()) continue;

            if (entity.getBoundingBox().inflate(0.3).clip(eye, aim).isPresent()) return false;
        }

        return true;
    }

    /** Straight line of sight from the eyes to the minecart, ignoring fire. */
    public static boolean hasLineOfSight(Vec3 eye, CartSpot spot) {
        if (mc.level == null || mc.player == null) return false;

        BlockHitResult hit = mc.level.clip(new ClipContext(eye, spot.aimPoint(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));

        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(spot.railPos());
    }
}
