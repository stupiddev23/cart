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
    public static CartSpot nearEntity(Entity target, double cartDistance, double placeRange, double selfDistance) {
        if (mc.level == null || mc.player == null) return null;

        BlockPos feet = BlockPos.containing(target.getX(), target.getY(), target.getZ());
        Vec3 targetCenter = new Vec3(target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ());
        Vec3 eye = mc.player.getEyePosition();

        CartSpot best = null;
        double bestScore = Double.MAX_VALUE;

        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -SEARCH_RADIUS; dx <= SEARCH_RADIUS; dx++) {
                for (int dz = -SEARCH_RADIUS; dz <= SEARCH_RADIUS; dz++) {
                    BlockPos railPos = feet.offset(dx, dy, dz);
                    if (!isValid(railPos, placeRange, selfDistance)) continue;

                    CartSpot candidate = new CartSpot(railPos);
                    Vec3 center = candidate.aimPoint();
                    double enemyDistance = center.distanceTo(targetCenter);
                    if (enemyDistance > cartDistance) continue;

                    // Prefer a cart whose arrow line does not pass through a player or mob, then the one
                    // closest to the target, then the one closest to us.
                    double score = (hasClearShot(eye, candidate) ? 0 : 100) + enemyDistance + center.distanceTo(eye) * 0.1;
                    if (score < bestScore) {
                        bestScore = score;
                        best = candidate;
                    }
                }
            }
        }

        return best;
    }

    /** Whether a rail and the minecart on it can be placed in this cell. */
    public static boolean isValid(BlockPos railPos, double placeRange, double selfDistance) {
        if (mc.level == null || mc.player == null) return false;

        // Plants are broken before the rail goes down, so a grassy or flowery cell is a valid spot.
        BlockState state = mc.level.getBlockState(railPos);
        if (!state.isAir() && !state.canBeReplaced() && !CartClear.isClearable(railPos)) return false;

        BlockPos supportPos = railPos.below();
        BlockState support = mc.level.getBlockState(supportPos);
        if (!support.isFaceSturdy(mc.level, supportPos, Direction.UP)) return false;
        if (!Blocks.RAIL.defaultBlockState().canSurvive(mc.level, railPos)) return false;

        // No player, mob or minecart standing in the cell.
        if (!mc.level.isUnobstructed(Blocks.RAIL.defaultBlockState(), railPos, CollisionContext.empty())) return false;

        CartSpot spot = new CartSpot(railPos);
        Vec3 eye = mc.player.getEyePosition();

        if (eye.distanceTo(Vec3.atCenterOf(railPos)) > placeRange) return false;
        if (selfDistance > 0 && mc.player.position().distanceTo(Vec3.atCenterOf(railPos)) < selfDistance) return false;

        return hasLineOfSight(eye, spot);
    }

    /**
     * Whether an arrow from the eyes reaches the cart without hitting a player or mob first - an arrow that
     * clips somebody standing in front of the cart never explodes it.
     */
    public static boolean hasClearShot(Vec3 eye, CartSpot spot) {
        if (mc.level == null || mc.player == null) return false;

        Vec3 aim = spot.aimPoint();
        AABB area = new AABB(eye, aim).inflate(0.5);

        for (Entity entity : mc.level.getEntities(mc.player, area)) {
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
