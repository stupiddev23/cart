package dev.cart.utils;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Finds places where a rail and a TNT minecart can actually go.
 *
 * <p>A valid cart spot needs air in the cell, a sturdy block below it for the rail to sit on, no entity
 * standing in it, to be within reach and outside the self safety radius, and to be visible from the eyes so
 * the arrow can fly there.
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

        BlockPos railPos;
        if (hit.getDirection() != Direction.UP && clickedState.canBeReplaced()) {
            // Aiming at grass and friends: the rail goes into that cell.
            railPos = clicked;
        } else {
            // Aiming at a block: the rail goes on top of it.
            railPos = clicked.above();
        }

        if (!isValid(railPos, placeRange, selfDistance)) return null;
        return new CartSpot(railPos);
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

                    // Prefer the cart that is closest to the target, then the one closest to us.
                    double score = enemyDistance + center.distanceTo(eye) * 0.1;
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

        BlockState state = mc.level.getBlockState(railPos);
        if (!state.isAir()) return false;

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

    /** Straight line of sight from the eyes to the minecart, ignoring fire. */
    public static boolean hasLineOfSight(Vec3 eye, CartSpot spot) {
        if (mc.level == null || mc.player == null) return false;

        BlockHitResult hit = mc.level.clip(new ClipContext(eye, spot.aimPoint(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player));

        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(spot.railPos());
    }
}
